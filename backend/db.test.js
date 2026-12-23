const test = require("node:test");
const assert = require("node:assert/strict");
const { Pool } = require("pg");
const schema = require("./schema");

const pool = new Pool({ connectionString: process.env.DATABASE_URL });

test("PostgreSQL schema is valid, repeatable, and enforces E.164 phone numbers", async () => {
  assert.ok(process.env.DATABASE_URL, "DATABASE_URL must be set for the integration test");
  const client = await pool.connect();
  try {
    await client.query(schema);
    await client.query(schema);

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

      const pushToken = "fcm-test-device-token-000000000000000000";
      const registeredToken = await client.query(
        "INSERT INTO device_push_tokens (token, user_id, platform) VALUES ($1, $2, 'android') RETURNING user_id",
        [pushToken, valid.rows[0].id]
      );
      assert.equal(registeredToken.rows[0].user_id, valid.rows[0].id);
      const refreshedToken = await client.query(
        `INSERT INTO device_push_tokens (token, user_id, platform) VALUES ($1, $2, 'android')
         ON CONFLICT (token) DO UPDATE SET user_id = EXCLUDED.user_id, updated_at = NOW()
         RETURNING user_id`,
        [pushToken, valid.rows[0].id]
      );
      assert.equal(refreshedToken.rows[0].user_id, valid.rows[0].id, "device tokens can be refreshed safely");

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
