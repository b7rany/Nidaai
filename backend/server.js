const http = require("node:http");
const crypto = require("node:crypto");
const { promisify } = require("node:util");
const scrypt = promisify(crypto.scrypt);
const { Pool } = require("pg");
const { GoogleAuth } = require("google-auth-library");
const { validateChannel, validateChannelUpdate } = require("./lib");
const { RtcTokenBuilder, RtcRole } = require("agora-token");
const handleMembershipRoute = require("./memberships");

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

const schema = require("./schema");

let firebaseAuth;
function firebasePushConfigured() {
  return Boolean(
    process.env.FIREBASE_PROJECT_ID &&
    process.env.FIREBASE_CLIENT_EMAIL &&
    process.env.FIREBASE_PRIVATE_KEY
  );
}

async function sendRoomAlertPush(deviceToken, data) {
  const projectId = String(process.env.FIREBASE_PROJECT_ID || "").trim();
  const credentials = {
    client_email: String(process.env.FIREBASE_CLIENT_EMAIL || "").trim(),
    private_key: String(process.env.FIREBASE_PRIVATE_KEY || "").replace(/\\n/g, "\n")
  };
  if (!projectId || !credentials.client_email || !credentials.private_key) {
    throw new Error("Firebase push credentials are not configured.");
  }
  if (!firebaseAuth) {
    firebaseAuth = new GoogleAuth({
      credentials,
      scopes: ["https://www.googleapis.com/auth/firebase.messaging"]
    });
  }
  const client = await firebaseAuth.getClient();
  const access = await client.getAccessToken();
  const response = await fetch(
    `https://fcm.googleapis.com/v1/projects/${projectId}/messages:send`,
    {
      method: "POST",
      headers: {
        authorization: `Bearer ${access.token || access}`,
        "content-type": "application/json"
      },
      body: JSON.stringify({
        message: {
          token: deviceToken,
          data,
          android: { priority: "HIGH", ttl: "60s" }
        }
      })
    }
  );
  const result = await response.json().catch(() => ({}));
  if (!response.ok) {
    const details = JSON.stringify(result);
    const invalid = /UNREGISTERED|registration-token-not-registered|NOT_FOUND/.test(details);
    return { ok: false, invalid, error: details };
  }
  return { ok: true, invalid: false };
}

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

async function createSession(client, userId, guestCode = null) {
  const token = crypto.randomBytes(32).toString("base64url");
  const tokenHash = crypto.createHash("sha256").update(token).digest("hex");
  await client.query(
    "INSERT INTO user_sessions (user_id, token_hash, expires_at, guest_code) VALUES ($1, $2, NOW() + ($3 * INTERVAL '1 day'), $4)",
    [userId, tokenHash, SESSION_DAYS, guestCode]
  );
  return token;
}

async function ensureDefaultChannelMembership(client, userId) {
  await client.query(
    `INSERT INTO channel_members (channel_id, user_id, role)
       SELECT id, $1, 'member'
         FROM channels
        WHERE code = '1' AND is_active = TRUE AND visibility = 'public'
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
    `SELECT u.id, COALESCE(s.guest_code, u.user_code) AS user_code, u.display_name, u.account_role,
            (s.guest_code IS NOT NULL) AS guest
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

  if (url.pathname === "/api/v1/auth/guest" && req.method === "POST") {
    if (!authRateAllowed(req)) return send(res, 429, { error: "محاولات كثيرة. حاول بعد قليل." });
    const body = await readJson(req);
    const displayName = typeof body?.display_name === "string" ? body.display_name.trim() : "";
    if (displayName.length < 2 || displayName.length > 60) return send(res, 400, { error: "اكتب اسم مستخدم من حرفين إلى 60 حرفاً." });
    const client = await pool.connect();
    try {
      await client.query("BEGIN");
      // Serialize allocation so two guests cannot receive the same currently active ID.
      await client.query("SELECT pg_advisory_xact_lock(731902)");
      const available = await client.query(
        `SELECT candidate::text AS guest_code
           FROM generate_series(10, 98) AS candidate
          WHERE NOT EXISTS (
            SELECT 1 FROM user_sessions s
             WHERE s.guest_code = candidate::text
               AND s.revoked_at IS NULL AND s.expires_at > NOW()
          )
          ORDER BY random()
          LIMIT 1`
      );
      if (!available.rows[0]) {
        await client.query("ROLLBACK");
        return send(res, 503, { error: "جميع أرقام الضيوف مشغولة حالياً. حاول بعد قليل." });
      }
      const guestCode = available.rows[0].guest_code;
      const randomPassword = crypto.randomBytes(32).toString("hex");
      const passwordHash = await makePasswordHash(randomPassword);
      const inserted = await client.query(
        "INSERT INTO users (display_name, password_hash, account_role) VALUES ($1, $2, 'user') RETURNING id, display_name, account_role",
        [displayName, passwordHash]
      );
      const user = inserted.rows[0];
      const token = await createSession(client, user.id, guestCode);
      await ensureDefaultChannelMembership(client, user.id);
      await client.query("COMMIT");
      return send(res, 201, {
        user: { id: user.id, user_code: guestCode, display_name: user.display_name, account_role: user.account_role, guest: true },
        token, token_type: "Bearer", expires_in: SESSION_DAYS * 86400
      });
    } catch (error) {
      await client.query("ROLLBACK");
      throw error;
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
    if (code !== "1") {
      return send(res, 400, { error: "يستخدم واضح قناة افتراضية واحدة فقط." });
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

    const loginCode = Number(user.user_code);
    const uid = user.guest ? 1000 + loginCode : loginCode;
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

  if (req.method === "GET" && url.pathname === "/api/v1/channels") {
    try {
      const result = await pool.query(
        "SELECT code, name, kind FROM channels WHERE code = '1' AND is_active = TRUE AND visibility = 'public'"
      );
      return send(res, 200, { channels: result.rows });
    } catch {
      return send(res, 503, { error: "تعذر تحميل القنوات حالياً." });
    }
  }


  // Register or refresh the current Android device's Firebase token.
  if (url.pathname === "/api/v1/push/register" && (req.method === "POST" || req.method === "DELETE")) {
    const user = await currentUser(req);
    if (!user) return send(res, 401, { error: "يلزم تسجيل الدخول." });
    const body = await readJson(req);
    const token = typeof body?.token === "string" ? body.token.trim() : "";
    if (token.length < 20 || token.length > 4096) {
      return send(res, 400, { error: "رمز إشعارات الجهاز غير صالح." });
    }
    if (req.method === "DELETE") {
      await pool.query("DELETE FROM device_push_tokens WHERE token = $1 AND user_id = $2", [token, user.id]);
      return send(res, 200, { status: "unregistered" });
    }
    await pool.query(
      `INSERT INTO device_push_tokens (token, user_id, platform)
       VALUES ($1, $2, 'android')
       ON CONFLICT (token) DO UPDATE
         SET user_id = EXCLUDED.user_id, platform = EXCLUDED.platform, updated_at = NOW()`,
      [token, user.id]
    );
    return send(res, 200, { status: "registered" });
  }

  // A room alert is sent to every other member of the public room (1).
  // The Android client vibrates in-room when foregrounded, otherwise it posts a notification.
  if (req.method === "POST" && url.pathname === "/api/v1/room/alert") {
    const user = await currentUser(req);
    if (!user) return send(res, 401, { error: "يلزم تسجيل الدخول." });
    const body = await readJson(req);
    const channelCode = String(body?.channel_code || "").trim();
    if (channelCode !== "1") return send(res, 400, { error: "التنبيه متاح للغرفة العامة فقط." });
    const membership = await pool.query(
      `SELECT c.id FROM channels c
         JOIN channel_members m ON m.channel_id = c.id
        WHERE c.code = '1' AND c.is_active = TRUE AND c.visibility = 'public'
          AND m.user_id = $1`,
      [user.id]
    );
    if (!membership.rowCount) return send(res, 403, { error: "يجب الانضمام إلى الغرفة العامة أولاً." });

    const recipients = await pool.query(
      `SELECT DISTINCT d.token
         FROM channel_members m
         JOIN device_push_tokens d ON d.user_id = m.user_id
        WHERE m.channel_id = $1 AND m.user_id <> $2`,
      [membership.rows[0].id, user.id]
    );
    if (!recipients.rowCount) return send(res, 200, { delivered: 0, message: "لا يوجد أعضاء آخرون مسجلون للإشعارات حالياً." });
    if (!firebasePushConfigured()) {
      return send(res, 503, { error: "إشعارات الهاتف لم تُفعّل بعد على الخادم." });
    }

    const cooldown = await pool.query(
      `UPDATE users SET last_room_alert_at = NOW()
        WHERE id = $1
          AND (last_room_alert_at IS NULL OR last_room_alert_at < NOW() - INTERVAL '10 seconds')
        RETURNING id`,
      [user.id]
    );
    if (!cooldown.rowCount) return send(res, 429, { error: "انتظر 10 ثوانٍ قبل إرسال تنبيه جديد." });

    const data = {
      type: "room_alert",
      title: "تنبيه من الغرفة",
      body: "هناك شخص بانتظارك في الغرفة",
      sender_name: String(user.display_name || "أحد الأعضاء").slice(0, 60),
      sender_code: String(user.user_code || ""),
      channel_code: "1"
    };
    const outcomes = await Promise.all(
      recipients.rows.map(async row => {
        try {
          return { token: row.token, ...(await sendRoomAlertPush(row.token, data)) };
        } catch (error) {
          return { token: row.token, ok: false, invalid: false, error: error.message };
        }
      })
    );
    const invalidTokens = outcomes.filter(item => item.invalid).map(item => item.token);
    if (invalidTokens.length) {
      await pool.query("DELETE FROM device_push_tokens WHERE token = ANY($1::text[])", [invalidTokens]);
    }
    const delivered = outcomes.filter(item => item.ok).length;
    return send(res, 200, { delivered, failed: outcomes.length - delivered });
  }

  // Text-only channel chat. Membership is checked for every read and write.
  if ((req.method === "GET" || req.method === "POST") && url.pathname === "/api/v1/messages") {
    const user = await currentUser(req);
    if (!user) return send(res, 401, { error: "يلزم تسجيل الدخول." });
    const messageBody = req.method === "POST" ? await readJson(req) : null;
    const channelCode = String(req.method === "GET" ? url.searchParams.get("channel") || "" : messageBody?.channel_code || "").trim();
    if (channelCode !== "1") return send(res, 400, { error: "يستخدم واضح قناة افتراضية واحدة فقط." });
    const membership = await pool.query(
      `SELECT c.id FROM channels c JOIN channel_members m ON m.channel_id = c.id
        WHERE c.code = $1 AND c.is_active = TRUE AND m.user_id = $2`,
      [channelCode, user.id]
    );
    if (!membership.rowCount) return send(res, 403, { error: "يجب الانضمام إلى القناة لعرض المحادثة." });
    const channelId = membership.rows[0].id;
    if (req.method === "GET") {
      const afterId = Math.max(0, Number(url.searchParams.get("after") || 0) || 0);
      const result = await pool.query(
        `SELECT m.id, m.body, m.created_at, COALESCE(s.guest_code, u.user_code, '??') AS sender_code,
                u.display_name
           FROM channel_messages m JOIN users u ON u.id = m.user_id
           LEFT JOIN LATERAL (
             SELECT guest_code FROM user_sessions
              WHERE user_id = u.id AND guest_code IS NOT NULL
              ORDER BY created_at DESC LIMIT 1
           ) s ON TRUE
          WHERE m.channel_id = $1 AND (
            ($2 > 0 AND m.id > $2) OR
            ($2 = 0 AND m.id IN (
              SELECT id FROM channel_messages WHERE channel_id = $1 ORDER BY id DESC LIMIT 100
            ))
          )
          ORDER BY m.id ASC LIMIT 100`,
        [channelId, afterId]
      );
      return send(res, 200, { messages: result.rows });
    }
    const message = typeof messageBody?.body === "string" ? messageBody.body.trim() : "";
    if (!message || message.length > 1000 || /[\\u0000-\\u0008\\u000B\\u000C\\u000E-\\u001F]/u.test(message)) {
      return send(res, 400, { error: "اكتب رسالة نصية من 1 إلى 1000 حرف." });
    }
    const result = await pool.query(
      `INSERT INTO channel_messages (channel_id, user_id, body)
       VALUES ($1, $2, $3)
       RETURNING id, body, created_at`,
      [channelId, user.id, message]
    );
    return send(res, 201, { message: { ...result.rows[0], sender_code: user.user_code, display_name: user.display_name } });
  }

  const membershipHandled = await handleMembershipRoute({ req, res, url, pool, currentUser, send, readJson });
  if (membershipHandled) return;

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

async function migratePublicChannelToOne() {
  const client = await pool.connect();
  try {
    await client.query("BEGIN");
    const oldRoom = await client.query("SELECT id FROM channels WHERE code = '101' FOR UPDATE");
    const roomOne = await client.query("SELECT id, kind, visibility FROM channels WHERE code = '1' FOR UPDATE");

    if (roomOne.rowCount && (roomOne.rows[0].kind !== "general" || roomOne.rows[0].visibility !== "public")) {
      throw new Error("Channel code 1 is already assigned to a non-public channel; refusing to overwrite it.");
    }

    if (oldRoom.rowCount && roomOne.rowCount) {
      const oldId = oldRoom.rows[0].id;
      const newId = roomOne.rows[0].id;
      await client.query(
        `INSERT INTO channel_members (channel_id, user_id, role, joined_at)
         SELECT $1, user_id, role, joined_at FROM channel_members WHERE channel_id = $2
         ON CONFLICT (channel_id, user_id) DO NOTHING`,
        [newId, oldId]
      );
      await client.query("UPDATE channel_messages SET channel_id = $1 WHERE channel_id = $2", [newId, oldId]);
      await client.query("UPDATE channel_invitations SET channel_id = $1 WHERE channel_id = $2", [newId, oldId]);
      await client.query("DELETE FROM channels WHERE id = $1", [oldId]);
    } else if (oldRoom.rowCount) {
      // Rename the existing row so all memberships, messages and invitations remain intact.
      await client.query(
        "UPDATE channels SET code = '1', name = 'القناة العامة', kind = 'general', visibility = 'public', is_active = TRUE, updated_at = NOW() WHERE id = $1",
        [oldRoom.rows[0].id]
      );
    } else if (roomOne.rowCount) {
      await client.query(
        "UPDATE channels SET name = 'القناة العامة', is_active = TRUE, updated_at = NOW() WHERE id = $1",
        [roomOne.rows[0].id]
      );
    } else {
      await client.query(
        "INSERT INTO channels (code, name, kind, visibility) VALUES ('1', 'القناة العامة', 'general', 'public')"
      );
    }
    await client.query("COMMIT");
  } catch (error) {
    await client.query("ROLLBACK");
    throw error;
  } finally {
    client.release();
  }
}

async function start() {
  await pool.query(schema);
  await migratePublicChannelToOne();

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
