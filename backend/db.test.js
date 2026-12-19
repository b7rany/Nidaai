const test = require("node:test");
const assert = require("node:assert/strict");
const { Pool } = require("pg");
const schema = require("./schema");
const accountAuth = require("./account-auth");

const pool = new Pool({ connectionString: process.env.DATABASE_URL });

test("PostgreSQL schema is valid, repeatable, and enforces E.164 phone numbers", async () => {
  assert.ok(process.env.DATABASE_URL, "DATABASE_URL must be set for the integration test");
  const client = await pool.connect();
  try {
    await client.query(schema);
    await client.query(schema);
    await accountAuth.bootstrap(pool, async () => "test-hash");
    await accountAuth.bootstrap(pool, async () => "test-hash");

    // A legacy phone account must receive the next free public ID, not collide
    // with an already-created numbered account when bootstrap runs again.
    await client.query(
      "INSERT INTO users (public_id, display_name, password_hash, account_role) VALUES ('001', 'حساب مرقم', 'test-hash', 'user')"
    );
    const legacy = await client.query(
      "INSERT INTO users (phone_e164, display_name, password_hash, legacy_phone_account) VALUES ($1, $2, $3, TRUE) RETURNING id",
      ["+967700000099", "حساب قديم", "test-hash"]
    );
    await accountAuth.bootstrap(pool, async () => "test-hash");
    const migratedLegacy = await client.query("SELECT public_id FROM users WHERE id = $1", [legacy.rows[0].id]);
    assert.equal(migratedLegacy.rows[0].public_id, "002", "legacy accounts are assigned the next free ID without collisions");
    const migration = await client.query("SELECT public_id, secret_question_id, secret_answer_hash, legacy_phone_account FROM users LIMIT 0");
    assert.ok(migration.fields.length >= 4, "numbered account migration columns exist");
    const delegation = await client.query("SELECT enabled FROM admin_delegation WHERE id = 1");
    assert.equal(delegation.rowCount, 1, "the supervisor delegation record is initialized");
    for (const table of ["user_activity", "user_notifications", "voice_sessions", "voice_presence"]) {
      const exists = await client.query("SELECT to_regclass($1) AS table_name", ["public." + table]);
      assert.ok(exists.rows[0].table_name, table + " migration table exists");
    }

    await client.query("BEGIN");
    try {
      const valid = await client.query(
        "INSERT INTO users (phone_e164, display_name, password_hash) VALUES ($1, $2, $3) RETURNING id",
        ["+967700000001", "اختبار واضح", "test-hash"]
      );
      assert.ok(valid.rows[0].id);

      await client.query(
        "INSERT INTO channels (code, name, kind, visibility) VALUES ('101', 'القناة العامة', 'general', 'public') ON CONFLICT (code) DO NOTHING"
      );
      const membership = await client.query(
        `INSERT INTO channel_members (channel_id, user_id, role)
           SELECT id, $1, 'member'
             FROM channels
            WHERE code = '101' AND is_active = TRUE AND visibility = 'public'
           ON CONFLICT (channel_id, user_id) DO NOTHING
           RETURNING user_id`,
        [valid.rows[0].id]
      );
      assert.equal(membership.rowCount, 1, "new users can join the default public channel");
      const duplicateMembership = await client.query(
        `INSERT INTO channel_members (channel_id, user_id, role)
           SELECT id, $1, 'member'
             FROM channels
            WHERE code = '101' AND is_active = TRUE AND visibility = 'public'
           ON CONFLICT (channel_id, user_id) DO NOTHING
           RETURNING user_id`,
        [valid.rows[0].id]
      );
      assert.equal(duplicateMembership.rowCount, 0, "default channel membership is idempotent");

      const channel = await client.query("SELECT id FROM channels WHERE code = '101'");
      const message = await client.query(
        "INSERT INTO channel_messages (channel_id, user_id, body) VALUES ($1, $2, $3) RETURNING body",
        [channel.rows[0].id, valid.rows[0].id, "اختبار المحادثة"]
      );
      assert.equal(message.rows[0].body, "اختبار المحادثة", "channel messages persist with their channel membership");

      const memberRole = await client.query(
        "SELECT role FROM channel_members WHERE channel_id = $1 AND user_id = $2",
        [channel.rows[0].id, valid.rows[0].id]
      );
      assert.equal(memberRole.rows[0].role, "member", "channel members have an explicit role");

      await client.query("SAVEPOINT invalid_reserved_id");
      await assert.rejects(
        client.query(
          "INSERT INTO users (public_id, display_name, password_hash, account_role) VALUES ('000', 'حساب غير مصرح', 'test-hash', 'user')"
        ),
        error => error.code === "23514"
      );
      await client.query("ROLLBACK TO SAVEPOINT invalid_reserved_id");
      await client.query("SAVEPOINT invalid_public_id_format");
      await assert.rejects(
        client.query(
          "INSERT INTO users (public_id, display_name, password_hash, account_role) VALUES ('12A', 'معرّف غير صالح', 'test-hash', 'user')"
        ),
        error => error.code === "23514"
      );
      await client.query("ROLLBACK TO SAVEPOINT invalid_public_id_format");

      await assert.rejects(
        client.query(
          "INSERT INTO users (phone_e164, display_name, password_hash) VALUES ($1, $2, $3)",
          ["967700000002", "اختبار آخر", "test-hash"]
        ),
        error => error.code === "23514"
      );
    } finally {
      await client.query("ROLLBACK");
    }
  } finally {
    client.release();
    await pool.end();
  }
});
