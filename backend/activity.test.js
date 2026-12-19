const test = require("node:test");
const assert = require("node:assert/strict");
const handleActivityRoute = require("./activity");

function responseCapture() {
  return {
    status: 0,
    payload: null,
    send(status, payload) {
      this.status = status;
      this.payload = payload;
    }
  };
}

test("activity handler leaves unrelated API routes untouched", async () => {
  let authCalls = 0;
  const res = responseCapture();
  const handled = await handleActivityRoute({
    req: { method: "GET" },
    res,
    url: new URL("https://api.example.test/api/v1/channels"),
    pool: {},
    currentUser: async () => { authCalls += 1; return null; },
    send: (_response, status, payload) => res.send(status, payload),
    readJson: async () => ({})
  });
  assert.equal(handled, false);
  assert.equal(authCalls, 0);
});

test("activity routes require an authenticated session", async () => {
  const res = responseCapture();
  const handled = await handleActivityRoute({
    req: { method: "GET" },
    res,
    url: new URL("https://api.example.test/api/v1/activity"),
    pool: {},
    currentUser: async () => null,
    send: (_response, status, payload) => res.send(status, payload),
    readJson: async () => ({})
  });
  assert.equal(handled, true);
  assert.equal(res.status, 401);
});

test("voice presence rejects invalid actions before database access", async () => {
  const res = responseCapture();
  const handled = await handleActivityRoute({
    req: { method: "POST" },
    res,
    url: new URL("https://api.example.test/api/v1/voice/presence"),
    pool: { query: async () => { throw new Error("database should not be called"); } },
    currentUser: async () => ({ id: 10 }),
    send: (_response, status, payload) => res.send(status, payload),
    readJson: async () => ({ action: "unknown", channel_code: "101" })
  });
  assert.equal(handled, true);
  assert.equal(res.status, 400);
});
