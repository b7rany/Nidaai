const http = require("node:http");
const crypto = require("node:crypto");
const { promisify } = require("node:util");
const scrypt = promisify(crypto.scrypt);
const { Pool } = require("pg");
const { validateChannel, validateChannelUpdate } = require("./lib");
const { RtcTokenBuilder, RtcRole } = require("agora-token");
const handleMembershipRoute = require("./memberships");
const accountAuth = require("./account-auth");
const handleMessageRoute = require("./messages");
const handleChannelMemberRoute = require("./channel-members");
const handleActivityRoute = require("./activity");

const PORT = Number(process.env.PORT || 10000);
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

const schema = require("./schema");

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

async function ensureDefaultChannelMembership(client, userId) {
  await client.query(
    `INSERT INTO channel_members (channel_id, user_id, role)
       SELECT id, $1, 'member'
         FROM channels
        WHERE code = '101' AND is_active = TRUE AND visibility = 'public'
       ON CONFLICT (channel_id, user_id) DO NOTHING`,
    [userId]
  );
}

async function currentUser(req) {
  const header = String(req.headers.authorization || "");
  const match = header.match(/^Bearer ([A-Za-z0-9_-]{40,60})$/);
  if (!match) return null;
  const tokenHash = crypto.createHash("sha256").update(match[1]).digest("hex");
  const result = await pool.query(
    `SELECT u.id, u.phone_e164, u.public_id, u.display_name, u.account_role,
            COALESCE(d.enabled, FALSE) AS is_delegated
       FROM user_sessions s JOIN users u ON u.id = s.user_id
       LEFT JOIN admin_delegation d ON d.id = 1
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

  const accountHandled = await accountAuth.handle({ req, res, url, pool, currentUser, send, readJson, makePasswordHash, checkPassword, createSession, ensureDefaultChannelMembership, authRateAllowed });
  if (accountHandled) return;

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
      await ensureDefaultChannelMembership(client, inserted.rows[0].id);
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
      await ensureDefaultChannelMembership(client, user.id);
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

  if (req.method === "POST" && url.pathname === "/api/v1/rtc/token") {
    const user = await currentUser(req);
    if (!user) return send(res, 401, { error: "يلزم تسجيل الدخول." });

    const appId = String(process.env.AGORA_APP_ID || "").trim();
    const appCertificate = String(process.env.AGORA_APP_CERTIFICATE || "").trim();
    if (!appId || !appCertificate) {
      return send(res, 503, { error: "خدمة الصوت لم تُفعّل على الخادم بعد." });
    }

    const body = await readJson(req);
    const code = String(body?.channel_code || "").trim();
    if (!/^[0-9]{3}$/.test(code)) {
      return send(res, 400, { error: "رقم القناة غير صحيح." });
    }

    const access = await pool.query(
      `SELECT c.code
         FROM channels c
         JOIN channel_members m ON m.channel_id = c.id
        WHERE c.code = $1 AND c.is_active = TRUE AND m.user_id = $2`,
      [code, user.id]
    );
    if (!access.rowCount) {
      return send(res, 403, { error: "يجب الانضمام إلى القناة قبل بدء النداء." });
    }

    const uid = Number(user.id);
    if (!Number.isSafeInteger(uid) || uid < 1 || uid > 4294967295) {
      return send(res, 503, { error: "تعذر تخصيص معرّف صوتي للحساب." });
    }

    const channelName = `wadeh-${code}`;
    const expiresIn = 3600;
    const rtcToken = RtcTokenBuilder.buildTokenWithUid(
      appId,
      appCertificate,
      channelName,
      uid,
      RtcRole.PUBLISHER,
      expiresIn,
      expiresIn
    );
    return send(res, 200, {
      app_id: appId,
      channel_name: channelName,
      uid,
      token: rtcToken,
      expires_in: expiresIn
    });
  }

  if (req.method === "GET" && url.pathname === "/api/v1/stats") {
    const user = await currentUser(req);
    if (!user) return send(res, 401, { error: "يلزم تسجيل الدخول لعرض الإحصائيات." });
    await pool.query(
      "UPDATE voice_sessions s SET ended_at = p.last_seen_at, duration_seconds = GREATEST(0, FLOOR(EXTRACT(EPOCH FROM (p.last_seen_at - s.started_at)))::int) FROM voice_presence p WHERE s.user_id = p.user_id AND s.channel_id = p.channel_id AND s.ended_at IS NULL AND p.last_seen_at <= NOW() - INTERVAL '45 seconds'"
    );
    await pool.query("DELETE FROM voice_presence WHERE last_seen_at <= NOW() - INTERVAL '45 seconds'");
    const result = await pool.query(
      `SELECT
         (SELECT COUNT(*)::int FROM users WHERE public_id IS NOT NULL AND is_active = TRUE) AS active_accounts,
         (SELECT COUNT(*)::int FROM channels WHERE is_active = TRUE) AS active_channels,
         (SELECT COUNT(*)::int FROM channel_messages) AS total_messages,
         (SELECT COUNT(*)::int FROM channel_members m JOIN users u ON u.id = m.user_id WHERE u.is_active = TRUE) AS channel_memberships,
         (SELECT COUNT(*)::int FROM voice_presence p JOIN users u ON u.id = p.user_id WHERE u.is_active = TRUE AND p.last_seen_at > NOW() - INTERVAL '45 seconds') AS active_voice_users,
         (SELECT COALESCE(SUM(duration_seconds), 0)::bigint / 60 FROM voice_sessions WHERE ended_at IS NOT NULL) AS total_voice_minutes`
    );
    return send(res, 200, { statistics: result.rows[0] });
  }

  const activityHandled = await handleActivityRoute({ req, res, url, pool, currentUser, send, readJson });
  if (activityHandled) return;

  const messageHandled = await handleMessageRoute({ req, res, url, pool, currentUser, send, readJson });
  if (messageHandled) return;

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

  const channelMemberHandled = await handleChannelMemberRoute({ req, res, url, pool, currentUser, send, readJson });
  if (channelMemberHandled) return;

  const membershipHandled = await handleMembershipRoute({ req, res, url, pool, currentUser, send, readJson });
  if (membershipHandled) return;

  if (url.pathname.startsWith("/api/v1/admin/")) {
    const adminActor = await currentUser(req);
    if (!accountAuth.hasAdminAccess(adminActor)) {
      return send(res, adminActor ? 403 : 401, {
        error: adminActor ? "لا تملك صلاحية إدارة القنوات." : "يلزم تسجيل الدخول بحساب إداري مفوض."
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
      const { code, name, kind, visibility } = checked.value;
      const client = await pool.connect();
      try {
        await client.query("BEGIN");
        const result = await client.query(
          "INSERT INTO channels (code, name, kind, visibility) VALUES ($1, $2, $3, $4) RETURNING id, code, name, kind, visibility, is_active",
          [code, name, kind, visibility]
        );
        await client.query(
          "INSERT INTO admin_audit_log (actor_user_id, action, details) VALUES ($1, 'channel_created', $2)",
          [adminActor.id, JSON.stringify({ code, name, kind, visibility })]
        );
        await client.query("COMMIT");
        return send(res, 201, { channel: result.rows[0] });
      } catch (error) {
        await client.query("ROLLBACK");
        if (error.code === "23505") return send(res, 409, { error: "رقم القناة مستخدم بالفعل." });
        throw error;
      } finally {
        client.release();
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
      const client = await pool.connect();
      try {
        await client.query("BEGIN");
        const result = await client.query(
          `UPDATE channels SET ${assignments.join(", ")}, updated_at = NOW() WHERE id = ${values.length} RETURNING id, code, name, kind, visibility, is_active`,
          values
        );
        if (!result.rowCount) {
          await client.query("ROLLBACK");
          return send(res, 404, { error: "القناة غير موجودة." });
        }
        await client.query(
          "INSERT INTO admin_audit_log (actor_user_id, action, details) VALUES ($1, 'channel_updated', $2)",
          [adminActor.id, JSON.stringify({ channel_id: Number(match[1]), changes: checked.value })]
        );
        await client.query("COMMIT");
        return send(res, 200, { channel: result.rows[0] });
      } catch (error) {
        await client.query("ROLLBACK");
        if (error.code === "23505") return send(res, 409, { error: "رقم القناة مستخدم بالفعل." });
        throw error;
      } finally {
        client.release();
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
  await accountAuth.bootstrap(pool, makePasswordHash);
  await pool.query("INSERT INTO channels (code, name, kind, visibility) VALUES ($1, $2, $3, $4) ON CONFLICT (code) DO NOTHING", ["101", "القناة العامة", "general", "public"]);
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
