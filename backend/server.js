const http = require("node:http");
const crypto = require("node:crypto");
const { promisify } = require("node:util");
const scrypt = promisify(crypto.scrypt);
const { Pool } = require("pg");
const { validateChannel, validateChannelUpdate } = require("./lib");

const PORT = Number(process.env.PORT || 10000);
const ADMIN_API_KEY = process.env.ADMIN_API_KEY || "";
const DATABASE_URL = process.env.DATABASE_URL;

if (!DATABASE_URL) {
  console.error("DATABASE_URL is required. Configure a PostgreSQL database before starting Wadeh API.");
  process.exit(1);
}

const pool = new Pool({
  connectionString: DATABASE_URL,
  max: 5,
  idleTimeoutMillis: 30000,
  connectionTimeoutMillis: 10000,
  ...(process.env.DATABASE_SSL === "true"
    ? { ssl: { rejectUnauthorized: false } }
    : {})
});

const schema = `
CREATE TABLE IF NOT EXISTS users (
  id BIGSERIAL PRIMARY KEY,
  phone_e164 VARCHAR(16) NOT NULL UNIQUE
    CHECK (phone_e164 ~ '^[+][1-9][0-9]{7,14}
  display_name VARCHAR(60) NOT NULL
    CHECK (char_length(trim(display_name)) BETWEEN 2 AND 60),
  password_hash TEXT NOT NULL,
  account_role VARCHAR(10) NOT NULL DEFAULT 'user'
    CHECK (account_role IN ('user', 'admin')),
  is_active BOOLEAN NOT NULL DEFAULT TRUE,
  created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
  updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS channels (
  id BIGSERIAL PRIMARY KEY,
  code CHAR(3) NOT NULL UNIQUE,
  name VARCHAR(60) NOT NULL,
  kind VARCHAR(20) NOT NULL CHECK (kind IN ('general', 'humanitarian', 'private')),
  visibility VARCHAR(10) NOT NULL CHECK (visibility IN ('public', 'private')),
  is_active BOOLEAN NOT NULL DEFAULT TRUE,
  created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
  updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
  CHECK (code ~ '^[0-9]{3}$'),
  CHECK (kind <> 'private' OR visibility = 'private')
);

ALTER TABLE channels
  ADD COLUMN IF NOT EXISTS owner_id BIGINT REFERENCES users(id) ON DELETE SET NULL;

CREATE TABLE IF NOT EXISTS channel_members (
  channel_id BIGINT NOT NULL REFERENCES channels(id) ON DELETE CASCADE,
  user_id BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  role VARCHAR(12) NOT NULL DEFAULT 'member'
    CHECK (role IN ('owner', 'moderator', 'member')),
  joined_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
  PRIMARY KEY (channel_id, user_id)
);

CREATE INDEX IF NOT EXISTS channel_members_user_idx
  ON channel_members (user_id, channel_id);

CREATE TABLE IF NOT EXISTS channel_invitations (
  id BIGSERIAL PRIMARY KEY,
  channel_id BIGINT NOT NULL REFERENCES channels(id) ON DELETE CASCADE,
  token_hash CHAR(64) NOT NULL UNIQUE
    CHECK (token_hash ~ '^[a-f0-9]{64}$'),
  created_by BIGINT NOT NULL REFERENCES users(id),
  expires_at TIMESTAMPTZ NOT NULL,
  max_uses INTEGER NOT NULL DEFAULT 1 CHECK (max_uses BETWEEN 1 AND 1000),
  uses_count INTEGER NOT NULL DEFAULT 0 CHECK (uses_count BETWEEN 0 AND max_uses),
  revoked_at TIMESTAMPTZ,
  created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS channel_invitations_active_idx
  ON channel_invitations (channel_id, expires_at)
  WHERE revoked_at IS NULL;

CREATE TABLE IF NOT EXISTS user_sessions (
  id BIGSERIAL PRIMARY KEY,
  user_id BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  token_hash CHAR(64) NOT NULL UNIQUE
    CHECK (token_hash ~ '^[a-f0-9]{64}$'),
  expires_at TIMESTAMPTZ NOT NULL,
  revoked_at TIMESTAMPTZ,
  created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS user_sessions_user_idx
  ON user_sessions (user_id, expires_at)
  WHERE revoked_at IS NULL;

CREATE INDEX IF NOT EXISTS channels_public_active_idx
  ON channels (is_active, visibility, code);
`;

function send(res, status, payload) {
  const body = JSON.stringify(payload);
  res.writeHead(status, {
    "content-type": "application/json; charset=utf-8",
    "content-length": Buffer.byteLength(body),
    "cache-control": "no-store",
    "x-content-type-options": "nosniff"
  });
  res.end(body);
}

function authorized(req) {
  if (!ADMIN_API_KEY) return false;
  const supplied = String(req.headers["x-admin-key"] || "");
  const a = Buffer.from(supplied);
  const b = Buffer.from(ADMIN_API_KEY);
  return a.length === b.length && crypto.timingSafeEqual(a, b);
}

async function readJson(req) {
  const chunks = [];
  let size = 0;
  for await (const chunk of req) {
    size += chunk.length;
    if (size > 16384) throw Object.assign(new Error("حجم الطلب كبير."), { status: 413 });
    chunks.push(chunk);
  }
  try {
    return JSON.parse(Buffer.concat(chunks).toString("utf8"));
  } catch {
    throw Object.assign(new Error("صيغة JSON غير صحيحة."), { status: 400 });
  }
}

const authAttempts = new Map();
const SESSION_DAYS = 30;

function authRateAllowed(req) {
  const key = req.socket.remoteAddress || "unknown";
  const now = Date.now();
  const current = authAttempts.get(key);
  if (!current || current.resetAt <= now) {
    authAttempts.set(key, { count: 1, resetAt: now + 15 * 60 * 1000 });
    return true;
  }
  if (current.count >= 8) return false;
  current.count += 1;
  return true;
}

async function makePasswordHash(password) {
  const salt = crypto.randomBytes(16);
  const derived = await scrypt(password, salt, 64, { N: 16384, r: 8, p: 1, maxmem: 64 * 1024 * 1024 });
  return ["scrypt", "16384", "8", "1", salt.toString("hex"), derived.toString("hex")].join("$");
}

async function checkPassword(password, encoded) {
  const parts = String(encoded || "").split("$");
  if (parts.length !== 6 || parts[0] !== "scrypt") return false;
  const [, n, r, p, saltHex, hashHex] = parts;
  if (n !== "16384" || r !== "8" || p !== "1" || !/^[a-f0-9]{32}$/.test(saltHex) || !/^[a-f0-9]{128}$/.test(hashHex)) return false;
  const expected = Buffer.from(hashHex, "hex");
  const actual = await scrypt(password, Buffer.from(saltHex, "hex"), expected.length, { N: 16384, r: 8, p: 1, maxmem: 64 * 1024 * 1024 });
  return crypto.timingSafeEqual(actual, expected);
}

async function createSession(client, userId) {
  const token = crypto.randomBytes(32).toString("base64url");
  const tokenHash = crypto.createHash("sha256").update(token).digest("hex");
  await client.query(
    "INSERT INTO user_sessions (user_id, token_hash, expires_at) VALUES ($1, $2, NOW() + ($3 * INTERVAL '1 day'))",
    [userId, tokenHash, SESSION_DAYS]
  );
  return token;
}

async function currentUser(req) {
  const header = String(req.headers.authorization || "");
  const match = header.match(/^Bearer ([A-Za-z0-9_-]{40,60})$/);
  if (!match) return null;
  const tokenHash = crypto.createHash("sha256").update(match[1]).digest("hex");
  const result = await pool.query(
    `SELECT u.id, u.phone_e164, u.display_name, u.account_role
       FROM user_sessions s JOIN users u ON u.id = s.user_id
      WHERE s.token_hash = $1 AND s.revoked_at IS NULL AND s.expires_at > NOW()
        AND u.is_active = TRUE`,
    [tokenHash]
  );
  return result.rows[0] || null;
}

async function handle(req, res) {
  const url = new URL(req.url, "http://localhost");

  if (req.method === "GET" && url.pathname === "/healthz") {
    try {
      await pool.query("SELECT 1");
      return send(res, 200, { status: "ok", service: "wadeh-api", database: "connected" });
    } catch {
      return send(res, 503, { status: "unavailable", service: "wadeh-api", database: "disconnected" });
    }
  }

  if (url.pathname === "/api/v1/auth/register" && req.method === "POST") {
    if (!authRateAllowed(req)) return send(res, 429, { error: "محاولات كثيرة. حاول بعد قليل." });
    const body = await readJson(req);
    if (!body || typeof body !== "object" || Array.isArray(body)) return send(res, 400, { error: "بيانات الطلب غير صحيحة." });
    const phone = String(body.phone_e164 || "").trim();
    const displayName = typeof body.display_name === "string" ? body.display_name.trim() : "";
    const password = typeof body.password === "string" ? body.password : "";
    if (!(phone.startsWith("+") && /^[1-9][0-9]{7,14}$/.test(phone.slice(1))) || displayName.length < 2 || displayName.length > 60 || password.length < 10 || password.length > 128) {
      return send(res, 400, { error: "تحقق من رقم الهاتف والاسم وكلمة المرور (10 أحرف على الأقل)." });
    }
    const passwordHash = await makePasswordHash(password);
    const client = await pool.connect();
    try {
      await client.query("BEGIN");
      const inserted = await client.query(
        "INSERT INTO users (phone_e164, display_name, password_hash) VALUES ($1, $2, $3) RETURNING id, phone_e164, display_name, account_role",
        [phone, displayName, passwordHash]
      );
      const token = await createSession(client, inserted.rows[0].id);
      await client.query("COMMIT");
      return send(res, 201, { user: inserted.rows[0], token, token_type: "Bearer", expires_in: SESSION_DAYS * 86400 });
    } catch (error) {
      await client.query("ROLLBACK");
      if (error.code === "23505") return send(res, 409, { error: "تعذر إنشاء الحساب بهذه البيانات." });
      throw error;
    } finally {
      client.release();
    }
  }

  if (url.pathname === "/api/v1/auth/login" && req.method === "POST") {
    if (!authRateAllowed(req)) return send(res, 429, { error: "محاولات كثيرة. حاول بعد قليل." });
    const body = await readJson(req);
    if (!body || typeof body !== "object" || Array.isArray(body)) return send(res, 400, { error: "بيانات الطلب غير صحيحة." });
    const phone = String(body.phone_e164 || "").trim();
    const password = typeof body.password === "string" ? body.password : "";
    if (!(phone.startsWith("+") && /^[1-9][0-9]{7,14}$/.test(phone.slice(1))) || password.length < 1 || password.length > 128) {
      return send(res, 400, { error: "رقم الهاتف أو كلمة المرور غير صحيحة." });
    }
    const found = await pool.query(
      "SELECT id, phone_e164, display_name, account_role, password_hash FROM users WHERE phone_e164 = $1 AND is_active = TRUE",
      [phone]
    );
    const user = found.rows[0];
    const valid = await checkPassword(password, user?.password_hash);
    if (!user || !valid) return send(res, 401, { error: "رقم الهاتف أو كلمة المرور غير صحيحة." });
    const client = await pool.connect();
    try {
      const token = await createSession(client, user.id);
      return send(res, 200, {
        user: { id: user.id, phone_e164: user.phone_e164, display_name: user.display_name, account_role: user.account_role },
        token, token_type: "Bearer", expires_in: SESSION_DAYS * 86400
      });
    } finally {
      client.release();
    }
  }

  if (url.pathname === "/api/v1/auth/me" && req.method === "GET") {
    const user = await currentUser(req);
    return user ? send(res, 200, { user }) : send(res, 401, { error: "يلزم تسجيل الدخول." });
  }

  if (url.pathname === "/api/v1/auth/logout" && req.method === "POST") {
    const header = String(req.headers.authorization || "");
    const match = header.match(/^Bearer ([A-Za-z0-9_-]{40,60})$/);
    if (!match) return send(res, 401, { error: "يلزم تسجيل الدخول." });
    const tokenHash = crypto.createHash("sha256").update(match[1]).digest("hex");
    await pool.query("UPDATE user_sessions SET revoked_at = NOW() WHERE token_hash = $1 AND revoked_at IS NULL", [tokenHash]);
    return send(res, 200, { status: "logged_out" });
  }

  if (req.method === "GET" && url.pathname === "/api/v1/channels") {
    try {
      const result = await pool.query(
        "SELECT code, name, kind FROM channels WHERE is_active = TRUE AND visibility = 'public' ORDER BY code"
      );
      return send(res, 200, { channels: result.rows });
    } catch {
      return send(res, 503, { error: "تعذر تحميل القنوات حالياً." });
    }
  }

  if (url.pathname.startsWith("/api/v1/admin/")) {
    if (!authorized(req)) {
      return send(res, ADMIN_API_KEY ? 401 : 503, {
        error: ADMIN_API_KEY ? "مفتاح الإدارة غير صحيح." : "لم يتم إعداد مفتاح إدارة الخادم."
      });
    }

    if (req.method === "GET" && url.pathname === "/api/v1/admin/channels") {
      const result = await pool.query(
        "SELECT id, code, name, kind, visibility, is_active, created_at, updated_at FROM channels ORDER BY code"
      );
      return send(res, 200, { channels: result.rows });
    }

    if (req.method === "POST" && url.pathname === "/api/v1/admin/channels") {
      const body = await readJson(req);
      const checked = validateChannel(body);
      if (!checked.ok) return send(res, 400, { error: checked.error });
      try {
        const { code, name, kind, visibility } = checked.value;
        const result = await pool.query(
          "INSERT INTO channels (code, name, kind, visibility) VALUES ($1, $2, $3, $4) RETURNING id, code, name, kind, visibility, is_active",
          [code, name, kind, visibility]
        );
        return send(res, 201, { channel: result.rows[0] });
      } catch (error) {
        if (error.code === "23505") return send(res, 409, { error: "رقم القناة مستخدم بالفعل." });
        throw error;
      }
    }

    const match = url.pathname.match(/^\/api\/v1\/admin\/channels\/([0-9]+)$/);
    if (req.method === "PATCH" && match) {
      const body = await readJson(req);
      const checked = validateChannelUpdate(body);
      if (!checked.ok) return send(res, 400, { error: checked.error });
      const keys = Object.keys(checked.value);
      const assignments = keys.map((key, index) => `${key} = $${index + 1}`);
      const values = keys.map(key => checked.value[key]);
      values.push(Number(match[1]));
      try {
        const result = await pool.query(
          `UPDATE channels SET ${assignments.join(", ")}, updated_at = NOW() WHERE id = $${values.length} RETURNING id, code, name, kind, visibility, is_active`,
          values
        );
        if (!result.rowCount) return send(res, 404, { error: "القناة غير موجودة." });
        return send(res, 200, { channel: result.rows[0] });
      } catch (error) {
        if (error.code === "23505") return send(res, 409, { error: "رقم القناة مستخدم بالفعل." });
        throw error;
      }
    }

    return send(res, 404, { error: "المسار غير موجود." });
  }

  return send(res, 404, { error: "المسار غير موجود." });
}

const server = http.createServer((req, res) => {
  handle(req, res).catch(error => {
    console.error("Request failed:", error.message);
    if (!res.headersSent) send(res, error.status || 500, { error: error.status ? error.message : "حدث خطأ داخلي." });
    else res.destroy();
  });
});

async function start() {
  await pool.query(schema);
  server.listen(PORT, "0.0.0.0", () => {
    console.log(`Wadeh API listening on port ${PORT}`);
  });
}

async function shutdown() {
  server.close(async () => {
    await pool.end();
    process.exit(0);
  });
  setTimeout(() => process.exit(1), 10000).unref();
}

process.on("SIGTERM", shutdown);
process.on("SIGINT", shutdown);

start().catch(error => {
  console.error("Wadeh API startup failed:", error.message);
  process.exit(1);
});
),
  display_name VARCHAR(60) NOT NULL
    CHECK (char_length(trim(display_name)) BETWEEN 2 AND 60),
  password_hash TEXT NOT NULL,
  account_role VARCHAR(10) NOT NULL DEFAULT 'user'
    CHECK (account_role IN ('user', 'admin')),
  is_active BOOLEAN NOT NULL DEFAULT TRUE,
  created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
  updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS channels (
  id BIGSERIAL PRIMARY KEY,
  code CHAR(3) NOT NULL UNIQUE,
  name VARCHAR(60) NOT NULL,
  kind VARCHAR(20) NOT NULL CHECK (kind IN ('general', 'humanitarian', 'private')),
  visibility VARCHAR(10) NOT NULL CHECK (visibility IN ('public', 'private')),
  is_active BOOLEAN NOT NULL DEFAULT TRUE,
  created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
  updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
  CHECK (code ~ '^[0-9]{3}$'),
  CHECK (kind <> 'private' OR visibility = 'private')
);

ALTER TABLE channels
  ADD COLUMN IF NOT EXISTS owner_id BIGINT REFERENCES users(id) ON DELETE SET NULL;

CREATE TABLE IF NOT EXISTS channel_members (
  channel_id BIGINT NOT NULL REFERENCES channels(id) ON DELETE CASCADE,
  user_id BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  role VARCHAR(12) NOT NULL DEFAULT 'member'
    CHECK (role IN ('owner', 'moderator', 'member')),
  joined_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
  PRIMARY KEY (channel_id, user_id)
);

CREATE INDEX IF NOT EXISTS channel_members_user_idx
  ON channel_members (user_id, channel_id);

CREATE TABLE IF NOT EXISTS channel_invitations (
  id BIGSERIAL PRIMARY KEY,
  channel_id BIGINT NOT NULL REFERENCES channels(id) ON DELETE CASCADE,
  token_hash CHAR(64) NOT NULL UNIQUE
    CHECK (token_hash ~ '^[a-f0-9]{64}$'),
  created_by BIGINT NOT NULL REFERENCES users(id),
  expires_at TIMESTAMPTZ NOT NULL,
  max_uses INTEGER NOT NULL DEFAULT 1 CHECK (max_uses BETWEEN 1 AND 1000),
  uses_count INTEGER NOT NULL DEFAULT 0 CHECK (uses_count BETWEEN 0 AND max_uses),
  revoked_at TIMESTAMPTZ,
  created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS channel_invitations_active_idx
  ON channel_invitations (channel_id, expires_at)
  WHERE revoked_at IS NULL;

CREATE TABLE IF NOT EXISTS user_sessions (
  id BIGSERIAL PRIMARY KEY,
  user_id BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  token_hash CHAR(64) NOT NULL UNIQUE
    CHECK (token_hash ~ '^[a-f0-9]{64}$'),
  expires_at TIMESTAMPTZ NOT NULL,
  revoked_at TIMESTAMPTZ,
  created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS user_sessions_user_idx
  ON user_sessions (user_id, expires_at)
  WHERE revoked_at IS NULL;

CREATE INDEX IF NOT EXISTS channels_public_active_idx
  ON channels (is_active, visibility, code);
`;

function send(res, status, payload) {
  const body = JSON.stringify(payload);
  res.writeHead(status, {
    "content-type": "application/json; charset=utf-8",
    "content-length": Buffer.byteLength(body),
    "cache-control": "no-store",
    "x-content-type-options": "nosniff"
  });
  res.end(body);
}

function authorized(req) {
  if (!ADMIN_API_KEY) return false;
  const supplied = String(req.headers["x-admin-key"] || "");
  const a = Buffer.from(supplied);
  const b = Buffer.from(ADMIN_API_KEY);
  return a.length === b.length && crypto.timingSafeEqual(a, b);
}

async function readJson(req) {
  const chunks = [];
  let size = 0;
  for await (const chunk of req) {
    size += chunk.length;
    if (size > 16384) throw Object.assign(new Error("حجم الطلب كبير."), { status: 413 });
    chunks.push(chunk);
  }
  try {
    return JSON.parse(Buffer.concat(chunks).toString("utf8"));
  } catch {
    throw Object.assign(new Error("صيغة JSON غير صحيحة."), { status: 400 });
  }
}

const authAttempts = new Map();
const SESSION_DAYS = 30;

function authRateAllowed(req) {
  const key = req.socket.remoteAddress || "unknown";
  const now = Date.now();
  const current = authAttempts.get(key);
  if (!current || current.resetAt <= now) {
    authAttempts.set(key, { count: 1, resetAt: now + 15 * 60 * 1000 });
    return true;
  }
  if (current.count >= 8) return false;
  current.count += 1;
  return true;
}

async function makePasswordHash(password) {
  const salt = crypto.randomBytes(16);
  const derived = await scrypt(password, salt, 64, { N: 16384, r: 8, p: 1, maxmem: 64 * 1024 * 1024 });
  return ["scrypt", "16384", "8", "1", salt.toString("hex"), derived.toString("hex")].join("$");
}

async function checkPassword(password, encoded) {
  const parts = String(encoded || "").split("$");
  if (parts.length !== 6 || parts[0] !== "scrypt") return false;
  const [, n, r, p, saltHex, hashHex] = parts;
  if (n !== "16384" || r !== "8" || p !== "1" || !/^[a-f0-9]{32}$/.test(saltHex) || !/^[a-f0-9]{128}$/.test(hashHex)) return false;
  const expected = Buffer.from(hashHex, "hex");
  const actual = await scrypt(password, Buffer.from(saltHex, "hex"), expected.length, { N: 16384, r: 8, p: 1, maxmem: 64 * 1024 * 1024 });
  return crypto.timingSafeEqual(actual, expected);
}

async function createSession(client, userId) {
  const token = crypto.randomBytes(32).toString("base64url");
  const tokenHash = crypto.createHash("sha256").update(token).digest("hex");
  await client.query(
    "INSERT INTO user_sessions (user_id, token_hash, expires_at) VALUES ($1, $2, NOW() + ($3 * INTERVAL '1 day'))",
    [userId, tokenHash, SESSION_DAYS]
  );
  return token;
}

async function currentUser(req) {
  const header = String(req.headers.authorization || "");
  const match = header.match(/^Bearer ([A-Za-z0-9_-]{40,60})$/);
  if (!match) return null;
  const tokenHash = crypto.createHash("sha256").update(match[1]).digest("hex");
  const result = await pool.query(
    `SELECT u.id, u.phone_e164, u.display_name, u.account_role
       FROM user_sessions s JOIN users u ON u.id = s.user_id
      WHERE s.token_hash = $1 AND s.revoked_at IS NULL AND s.expires_at > NOW()
        AND u.is_active = TRUE`,
    [tokenHash]
  );
  return result.rows[0] || null;
}

async function handle(req, res) {
  const url = new URL(req.url, "http://localhost");

  if (req.method === "GET" && url.pathname === "/healthz") {
    try {
      await pool.query("SELECT 1");
      return send(res, 200, { status: "ok", service: "wadeh-api", database: "connected" });
    } catch {
      return send(res, 503, { status: "unavailable", service: "wadeh-api", database: "disconnected" });
    }
  }

  if (url.pathname === "/api/v1/auth/register" && req.method === "POST") {
    if (!authRateAllowed(req)) return send(res, 429, { error: "محاولات كثيرة. حاول بعد قليل." });
    const body = await readJson(req);
    if (!body || typeof body !== "object" || Array.isArray(body)) return send(res, 400, { error: "بيانات الطلب غير صحيحة." });
    const phone = String(body.phone_e164 || "").trim();
    const displayName = typeof body.display_name === "string" ? body.display_name.trim() : "";
    const password = typeof body.password === "string" ? body.password : "";
    if (!(phone.startsWith("+") && /^[1-9][0-9]{7,14}$/.test(phone.slice(1))) || displayName.length < 2 || displayName.length > 60 || password.length < 10 || password.length > 128) {
      return send(res, 400, { error: "تحقق من رقم الهاتف والاسم وكلمة المرور (10 أحرف على الأقل)." });
    }
    const passwordHash = await makePasswordHash(password);
    const client = await pool.connect();
    try {
      await client.query("BEGIN");
      const inserted = await client.query(
        "INSERT INTO users (phone_e164, display_name, password_hash) VALUES ($1, $2, $3) RETURNING id, phone_e164, display_name, account_role",
        [phone, displayName, passwordHash]
      );
      const token = await createSession(client, inserted.rows[0].id);
      await client.query("COMMIT");
      return send(res, 201, { user: inserted.rows[0], token, token_type: "Bearer", expires_in: SESSION_DAYS * 86400 });
    } catch (error) {
      await client.query("ROLLBACK");
      if (error.code === "23505") return send(res, 409, { error: "تعذر إنشاء الحساب بهذه البيانات." });
      throw error;
    } finally {
      client.release();
    }
  }

  if (url.pathname === "/api/v1/auth/login" && req.method === "POST") {
    if (!authRateAllowed(req)) return send(res, 429, { error: "محاولات كثيرة. حاول بعد قليل." });
    const body = await readJson(req);
    if (!body || typeof body !== "object" || Array.isArray(body)) return send(res, 400, { error: "بيانات الطلب غير صحيحة." });
    const phone = String(body.phone_e164 || "").trim();
    const password = typeof body.password === "string" ? body.password : "";
    if (!(phone.startsWith("+") && /^[1-9][0-9]{7,14}$/.test(phone.slice(1))) || password.length < 1 || password.length > 128) {
      return send(res, 400, { error: "رقم الهاتف أو كلمة المرور غير صحيحة." });
    }
    const found = await pool.query(
      "SELECT id, phone_e164, display_name, account_role, password_hash FROM users WHERE phone_e164 = $1 AND is_active = TRUE",
      [phone]
    );
    const user = found.rows[0];
    const valid = await checkPassword(password, user?.password_hash);
    if (!user || !valid) return send(res, 401, { error: "رقم الهاتف أو كلمة المرور غير صحيحة." });
    const client = await pool.connect();
    try {
      const token = await createSession(client, user.id);
      return send(res, 200, {
        user: { id: user.id, phone_e164: user.phone_e164, display_name: user.display_name, account_role: user.account_role },
        token, token_type: "Bearer", expires_in: SESSION_DAYS * 86400
      });
    } finally {
      client.release();
    }
  }

  if (url.pathname === "/api/v1/auth/me" && req.method === "GET") {
    const user = await currentUser(req);
    return user ? send(res, 200, { user }) : send(res, 401, { error: "يلزم تسجيل الدخول." });
  }

  if (url.pathname === "/api/v1/auth/logout" && req.method === "POST") {
    const header = String(req.headers.authorization || "");
    const match = header.match(/^Bearer ([A-Za-z0-9_-]{40,60})$/);
    if (!match) return send(res, 401, { error: "يلزم تسجيل الدخول." });
    const tokenHash = crypto.createHash("sha256").update(match[1]).digest("hex");
    await pool.query("UPDATE user_sessions SET revoked_at = NOW() WHERE token_hash = $1 AND revoked_at IS NULL", [tokenHash]);
    return send(res, 200, { status: "logged_out" });
  }

  if (req.method === "GET" && url.pathname === "/api/v1/channels") {
    try {
      const result = await pool.query(
        "SELECT code, name, kind FROM channels WHERE is_active = TRUE AND visibility = 'public' ORDER BY code"
      );
      return send(res, 200, { channels: result.rows });
    } catch {
      return send(res, 503, { error: "تعذر تحميل القنوات حالياً." });
    }
  }

  if (url.pathname.startsWith("/api/v1/admin/")) {
    if (!authorized(req)) {
      return send(res, ADMIN_API_KEY ? 401 : 503, {
        error: ADMIN_API_KEY ? "مفتاح الإدارة غير صحيح." : "لم يتم إعداد مفتاح إدارة الخادم."
      });
    }

    if (req.method === "GET" && url.pathname === "/api/v1/admin/channels") {
      const result = await pool.query(
        "SELECT id, code, name, kind, visibility, is_active, created_at, updated_at FROM channels ORDER BY code"
      );
      return send(res, 200, { channels: result.rows });
    }

    if (req.method === "POST" && url.pathname === "/api/v1/admin/channels") {
      const body = await readJson(req);
      const checked = validateChannel(body);
      if (!checked.ok) return send(res, 400, { error: checked.error });
      try {
        const { code, name, kind, visibility } = checked.value;
        const result = await pool.query(
          "INSERT INTO channels (code, name, kind, visibility) VALUES ($1, $2, $3, $4) RETURNING id, code, name, kind, visibility, is_active",
          [code, name, kind, visibility]
        );
        return send(res, 201, { channel: result.rows[0] });
      } catch (error) {
        if (error.code === "23505") return send(res, 409, { error: "رقم القناة مستخدم بالفعل." });
        throw error;
      }
    }

    const match = url.pathname.match(/^\/api\/v1\/admin\/channels\/([0-9]+)$/);
    if (req.method === "PATCH" && match) {
      const body = await readJson(req);
      const checked = validateChannelUpdate(body);
      if (!checked.ok) return send(res, 400, { error: checked.error });
      const keys = Object.keys(checked.value);
      const assignments = keys.map((key, index) => `${key} = $${index + 1}`);
      const values = keys.map(key => checked.value[key]);
      values.push(Number(match[1]));
      try {
        const result = await pool.query(
          `UPDATE channels SET ${assignments.join(", ")}, updated_at = NOW() WHERE id = $${values.length} RETURNING id, code, name, kind, visibility, is_active`,
          values
        );
        if (!result.rowCount) return send(res, 404, { error: "القناة غير موجودة." });
        return send(res, 200, { channel: result.rows[0] });
      } catch (error) {
        if (error.code === "23505") return send(res, 409, { error: "رقم القناة مستخدم بالفعل." });
        throw error;
      }
    }

    return send(res, 404, { error: "المسار غير موجود." });
  }

  return send(res, 404, { error: "المسار غير موجود." });
}

const server = http.createServer((req, res) => {
  handle(req, res).catch(error => {
    console.error("Request failed:", error.message);
    if (!res.headersSent) send(res, error.status || 500, { error: error.status ? error.message : "حدث خطأ داخلي." });
    else res.destroy();
  });
});

async function start() {
  await pool.query(schema);
  server.listen(PORT, "0.0.0.0", () => {
    console.log(`Wadeh API listening on port ${PORT}`);
  });
}

async function shutdown() {
  server.close(async () => {
    await pool.end();
    process.exit(0);
  });
  setTimeout(() => process.exit(1), 10000).unref();
}

process.on("SIGTERM", shutdown);
process.on("SIGINT", shutdown);

start().catch(error => {
  console.error("Wadeh API startup failed:", error.message);
  process.exit(1);
});
