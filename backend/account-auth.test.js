const test = require("node:test");
const assert = require("node:assert/strict");
const { validPassword, normalizeAnswer, configuredQuestions } = require("./account-auth");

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

test("public IDs are selected by users and exclude reserved administrator IDs", () => {
  const { validPublicId } = require("./account-auth");
  assert.equal(validPublicId("001"), true);
  assert.equal(validPublicId("527"), true);
  assert.equal(validPublicId("998"), true);
  assert.equal(validPublicId("000"), false);
  assert.equal(validPublicId("999"), false);
  assert.equal(validPublicId("12"), false);
  assert.equal(validPublicId("12A"), false);
});
