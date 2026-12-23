const test = require("node:test");
const assert = require("node:assert/strict");
const migratePublicChannelToOne = require("./public-channel-migration");

function mockPool({ legacy = [], roomOne = null } = {}) {
  const calls = [];
  const client = {
    async query(sql, params = []) {
      const normalized = sql.replace(/\\s+/g, " ").trim();
      calls.push({ sql: normalized, params });
      if (normalized.startsWith("SELECT id, code FROM channels")) return { rows: legacy, rowCount: legacy.length };
      if (normalized.startsWith("SELECT id, kind, visibility FROM channels")) return { rows: roomOne ? [roomOne] : [], rowCount: roomOne ? 1 : 0 };
      if (normalized.startsWith("INSERT INTO channels")) return { rows: [{ id: 1 }], rowCount: 1 };
      return { rows: [], rowCount: 0 };
    },
    release() {}
  };
  return { pool: { async connect() { return client; } }, calls };
}

test("merges legacy rooms 101 and 102 into existing room 1 without losing linked data", async () => {
  const { pool, calls } = mockPool({
    legacy: [{ id: 102, code: "102" }, { id: 101, code: "101" }],
    roomOne: { id: 1, kind: "general", visibility: "public" }
  });
  await migratePublicChannelToOne(pool);
  assert.equal(calls.filter(x => x.sql.startsWith("INSERT INTO channel_members")).length, 2);
  assert.equal(calls.filter(x => x.sql.startsWith("UPDATE channel_messages")).length, 2);
  assert.equal(calls.filter(x => x.sql.startsWith("UPDATE channel_invitations")).length, 2);
  assert.equal(calls.filter(x => x.sql.startsWith("DELETE FROM channels")).length, 2);
  assert.equal(calls.at(-1).sql, "COMMIT");
});

test("renames legacy room 102 in place when room 1 does not exist", async () => {
  const { pool, calls } = mockPool({ legacy: [{ id: 102, code: "102" }] });
  await migratePublicChannelToOne(pool);
  assert.ok(calls.some(x => x.sql.startsWith("UPDATE channels SET code = '1'") && x.params[0] === 102));
  assert.equal(calls.some(x => x.sql.startsWith("DELETE FROM channels")), false);
  assert.equal(calls.at(-1).sql, "COMMIT");
});

test("creates room 1 if no eligible public legacy room exists", async () => {
  const { pool, calls } = mockPool();
  await migratePublicChannelToOne(pool);
  assert.ok(calls.some(x => x.sql.startsWith("INSERT INTO channels")));
  assert.equal(calls.at(-1).sql, "COMMIT");
});

test("refuses to overwrite a private channel already using code 1", async () => {
  const { pool, calls } = mockPool({
    legacy: [{ id: 102, code: "102" }],
    roomOne: { id: 1, kind: "private", visibility: "private" }
  });
  await assert.rejects(migratePublicChannelToOne(pool), /non-public channel/);
  assert.equal(calls.at(-1).sql, "ROLLBACK");
  assert.equal(calls.some(x => x.sql.startsWith("DELETE FROM channels")), false);
});
