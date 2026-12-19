const http = require("node:http");
const crypto = require("node:crypto");
const { Pool } = require("pg");
const { validateChannel } = require("./lib");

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

    const match = url.pathname.match(/^\/api\/v1\/admin\/channels\/(\d+)$/);
    if (req.method === "PATCH" && match) {
      const body = await readJson(req);
      const allowed = {};
      if (typeof body.is_active === "boolean") allowed.is_active = body.is_active;
      if (typeof body.name === "string" && body.name.trim().length >= 2 && body.name.trim().length <= 60) {
        allowed.name = body.name.trim();
      }
      const keys = Object.keys(allowed);
      if (!keys.length) return send(res, 400, { error: "لا توجد تغييرات صالحة." });
      const assignments = keys.map((key, index) => `${key} = $${index + 1}`);
      const values = keys.map(key => allowed[key]);
      values.push(Number(match[1]));
      const result = await pool.query(
        `UPDATE channels SET ${assignments.join(", ")}, updated_at = NOW() WHERE id = $${values.length} RETURNING id, code, name, kind, visibility, is_active`,
        values
      );
      if (!result.rowCount) return send(res, 404, { error: "القناة غير موجودة." });
      return send(res, 200, { channel: result.rows[0] });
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
