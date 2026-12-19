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
