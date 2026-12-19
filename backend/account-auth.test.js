const test = require("node:test");
const assert = require("node:assert/strict");
const { Readable } = require("node:stream");
const accountAuth = require("./account-auth");
const { validPassword, normalizeAnswer, configuredQuestions } = accountAuth;

test("numbered-account passwords accept only 4 to 10 digits", () => {
  assert.equal(validPassword("1234"), true);
  assert.equal(validPassword("301211"), true);
  assert.equal(validPassword("1234567890"), true);
  assert.equal(validPassword("123"), false);
  assert.equal(validPassword("12345678901"), false);
  assert.equal(validPassword("12ab"), false);
});

test("secret answers are trimmed, Unicode-normalized, and case-insensitive", () => {
  assert.equal(normalizeAnswer("  مُحَمَّد  "), normalizeAnswer("مُحَمَّد"));
  assert.equal(normalizeAnswer("  Sana'a "), "sana'a");
});

test("the six owner-approved recovery questions are available by default", () => {
  delete process.env.SECURITY_QUESTIONS_JSON;
  const questions = configuredQuestions();
  assert.deepEqual(questions.map(question => question.id), [
    "primary_school",
    "first_teacher",
    "childhood_friend",
    "birth_city",
    "childhood_nickname",
    "first_street"
  ]);
  assert.equal(questions.length, 6);
});

test("invalid recovery-question configuration safely falls back to the six built-in questions", () => {
  process.env.SECURITY_QUESTIONS_JSON = "{invalid";
  assert.equal(configuredQuestions().length, 6);
  process.env.SECURITY_QUESTIONS_JSON = "[]";
  assert.equal(configuredQuestions().length, 6);
  delete process.env.SECURITY_QUESTIONS_JSON;
});

test("public IDs are selected by users and exclude reserved administrator IDs", () => {
  assert.equal(accountAuth.validPublicId("001"), true);
  assert.equal(accountAuth.validPublicId("527"), true);
  assert.equal(accountAuth.validPublicId("998"), true);
  assert.equal(accountAuth.validPublicId("000"), false);
  assert.equal(accountAuth.validPublicId("999"), false);
  assert.equal(accountAuth.validPublicId("12"), false);
  assert.equal(accountAuth.validPublicId("12A"), false);
});

test("registration returns HTTP 409 and the Arabic conflict message for an occupied public ID", async () => {
  const statements = [];
  const client = {
    async query(sql) {
      statements.push(sql.trim());
      if (sql.includes("SELECT 1 FROM users WHERE public_id")) {
        return { rowCount: 1, rows: [{ "?column?": 1 }] };
      }
      return { rowCount: 0, rows: [] };
    },
    release() {}
  };
  const req = Readable.from([Buffer.from(JSON.stringify({
    public_id: "527",
    display_name: "مستخدم تجريبي",
    password: "123456",
    secret_question_id: "primary_school",
    secret_answer: "مدرسة النور"
  }))]);
  req.method = "POST";
  req.socket = { remoteAddress: "127.0.0.1" };
  const response = {};
  let sent;
  const handled = await accountAuth.handle({
    req,
    res: response,
    url: new URL("http://localhost/api/v2/auth/register"),
    pool: { async connect() { return client; } },
    currentUser: async () => null,
    send(_res, status, body) { sent = { status, body }; return sent; },
    async readJson(stream) {
      const chunks = [];
      for await (const chunk of stream) chunks.push(chunk);
      return JSON.parse(Buffer.concat(chunks).toString("utf8"));
    },
    makePasswordHash: async value => "hash:" + value,
    checkPassword: async () => false,
    createSession: async () => "unused",
    ensureDefaultChannelMembership: async () => {},
    authRateAllowed: () => true
  });
  assert.equal(handled.status, 409);
  assert.equal(sent.body.error, "هذا المعرّف مستخدم من شخص آخر. اختر معرّفاً مختلفاً.");
  assert.ok(statements.includes("ROLLBACK"), "duplicate registration transaction is rolled back");
});


test("administrator access requires the reserved ID, matching role, and active delegation", () => {
  assert.equal(accountAuth.hasAdminAccess({ public_id: "000", account_role: "root_admin" }), true);
  assert.equal(accountAuth.hasAdminAccess({ public_id: "000", account_role: "user" }), false);
  assert.equal(accountAuth.hasAdminAccess({ public_id: "999", account_role: "supervisor", is_delegated: true }), true);
  assert.equal(accountAuth.hasAdminAccess({ public_id: "999", account_role: "user", is_delegated: true }), false);
  assert.equal(accountAuth.hasAdminAccess({ public_id: "999", account_role: "supervisor", is_delegated: false }), false);
  assert.equal(accountAuth.hasAdminAccess({ public_id: "001", account_role: "root_admin", is_delegated: true }), false);
});
