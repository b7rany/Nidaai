const VALID_EVENTS = new Set([
  "channel_joined",
  "channel_left",
  "voice_joined",
  "voice_left",
  "push_to_talk_started",
  "push_to_talk_stopped",
  "message_sent"
]);

function clampLimit(value, fallback = 50) {
  const parsed = Number(value);
  return Number.isInteger(parsed) ? Math.max(1, Math.min(100, parsed)) : fallback;
}

module.exports = async function handleActivityRoute({ req, res, url, pool, currentUser, send, readJson }) {
  const path = url.pathname;
  const handled =
    (req.method === "GET" && ["/api/v1/activity", "/api/v1/notifications"].includes(path)) ||
    (req.method === "PATCH" && /^\/api\/v1\/notifications\/[0-9]+\/read$/.test(path)) ||
    (req.method === "POST" && ["/api/v1/voice/presence", "/api/v1/activity/events"].includes(path));
  if (!handled) return false;

  const user = await currentUser(req);
  if (!user) {
    send(res, 401, { error: "يلزم تسجيل الدخول." });
    return true;
  }

  if (req.method === "GET" && url.pathname === "/api/v1/activity") {
    const limit = clampLimit(url.searchParams.get("limit"));
    const result = await pool.query(
      `SELECT a.id, a.event_type, a.channel_code, a.metadata, a.created_at,
              c.name AS channel_name
         FROM user_activity a
         LEFT JOIN channels c ON c.code = a.channel_code
        WHERE a.user_id = $1
        ORDER BY a.created_at DESC, a.id DESC
        LIMIT $2`,
      [user.id, limit]
    );
    send(res, 200, { entries: result.rows });
    return true;
  }

  if (req.method === "GET" && url.pathname === "/api/v1/notifications") {
    const limit = clampLimit(url.searchParams.get("limit"));
    const result = await pool.query(
      `SELECT id, notification_type, title, body, is_read, created_at
         FROM user_notifications
        WHERE user_id = $1
        ORDER BY created_at DESC, id DESC
        LIMIT $2`,
      [user.id, limit]
    );
    const unread = await pool.query(
      "SELECT COUNT(*)::int AS count FROM user_notifications WHERE user_id = $1 AND is_read = FALSE",
      [user.id]
    );
    send(res, 200, { notifications: result.rows, unread_count: unread.rows[0].count });
    return true;
  }

  const readMatch = url.pathname.match(/^\/api\/v1\/notifications\/([0-9]+)\/read$/);
  if (req.method === "PATCH" && readMatch) {
    const result = await pool.query(
      "UPDATE user_notifications SET is_read = TRUE WHERE id = $1 AND user_id = $2 RETURNING id, is_read",
      [Number(readMatch[1]), user.id]
    );
    if (!result.rowCount) {
      send(res, 404, { error: "الإشعار غير موجود." });
      return true;
    }
    send(res, 200, { notification: result.rows[0] });
    return true;
  }

  if (req.method === "POST" && url.pathname === "/api/v1/voice/presence") {
    const body = await readJson(req);
    const action = String(body?.action || "");
    const code = String(body?.channel_code || "").trim();
    if (!/^[0-9]{3}$/.test(code) || !["join", "heartbeat", "leave", "talk_start", "talk_stop"].includes(action)) {
      send(res, 400, { error: "بيانات حالة الاتصال غير صحيحة." });
      return true;
    }
    const channelResult = await pool.query(
      `SELECT c.id FROM channels c
         JOIN channel_members m ON m.channel_id = c.id
        WHERE c.code = $1 AND c.is_active = TRUE AND m.user_id = $2`,
      [code, user.id]
    );
    if (!channelResult.rowCount) {
      send(res, 403, { error: "يجب أن تكون عضواً في القناة لتسجيل حضورك." });
      return true;
    }
    const channelId = channelResult.rows[0].id;
    const client = await pool.connect();
    try {
      await client.query("BEGIN");
      if (action === "join") {
        await client.query(
          "INSERT INTO voice_sessions (user_id, channel_id, started_at) VALUES ($1, $2, NOW())",
          [user.id, channelId]
        );
        await client.query(
          `INSERT INTO voice_presence (user_id, channel_id, last_seen_at)
           VALUES ($1, $2, NOW())
           ON CONFLICT (user_id, channel_id) DO UPDATE SET last_seen_at = NOW()`,
          [user.id, channelId]
        );
        await client.query(
          "INSERT INTO user_activity (user_id, event_type, channel_code) VALUES ($1, 'voice_joined', $2)",
          [user.id, code]
        );
      } else if (action === "heartbeat") {
        const presence = await client.query(
          "UPDATE voice_presence SET last_seen_at = NOW() WHERE user_id = $1 AND channel_id = $2 RETURNING user_id",
          [user.id, channelId]
        );
        if (!presence.rowCount) {
          await client.query(
            "INSERT INTO voice_presence (user_id, channel_id, last_seen_at) VALUES ($1, $2, NOW()) ON CONFLICT (user_id, channel_id) DO UPDATE SET last_seen_at = NOW()",
            [user.id, channelId]
          );
          await client.query(
            "INSERT INTO voice_sessions (user_id, channel_id, started_at) VALUES ($1, $2, NOW())",
            [user.id, channelId]
          );
        }
      } else if (action === "leave") {
        await client.query(
          "UPDATE voice_sessions SET ended_at = NOW(), duration_seconds = GREATEST(0, FLOOR(EXTRACT(EPOCH FROM (NOW() - started_at)))::int) WHERE user_id = $1 AND channel_id = $2 AND ended_at IS NULL",
          [user.id, channelId]
        );
        await client.query("DELETE FROM voice_presence WHERE user_id = $1 AND channel_id = $2", [user.id, channelId]);
        await client.query(
          "INSERT INTO user_activity (user_id, event_type, channel_code) VALUES ($1, 'voice_left', $2)",
          [user.id, code]
        );
      } else if (action === "talk_start" || action === "talk_stop") {
        await client.query(
          "UPDATE voice_presence SET last_seen_at = NOW() WHERE user_id = $1 AND channel_id = $2",
          [user.id, channelId]
        );
        await client.query(
          "INSERT INTO user_activity (user_id, event_type, channel_code) VALUES ($1, $2, $3)",
          [user.id, action === "talk_start" ? "push_to_talk_started" : "push_to_talk_stopped", code]
        );
      }
      await client.query("COMMIT");
      send(res, 200, { status: "recorded" });
    } catch (error) {
      await client.query("ROLLBACK");
      throw error;
    } finally {
      client.release();
    }
    return true;
  }

  if (req.method === "POST" && url.pathname === "/api/v1/activity/events") {
    const body = await readJson(req);
    const event = String(body?.event_type || "");
    const code = body?.channel_code == null ? null : String(body.channel_code).trim();
    if (!VALID_EVENTS.has(event) || (code !== null && !/^[0-9]{3}$/.test(code))) {
      send(res, 400, { error: "نوع النشاط أو رقم القناة غير صحيح." });
      return true;
    }
    if (code) {
      const membership = await pool.query(
        `SELECT 1 FROM channels c JOIN channel_members m ON m.channel_id = c.id
          WHERE c.code = $1 AND m.user_id = $2 AND c.is_active = TRUE`,
        [code, user.id]
      );
      if (!membership.rowCount) {
        send(res, 403, { error: "لا يمكنك تسجيل نشاط في قناة لست عضواً فيها." });
        return true;
      }
    }
    await pool.query(
      "INSERT INTO user_activity (user_id, event_type, channel_code, metadata) VALUES ($1, $2, $3, $4)",
      [user.id, event, code, JSON.stringify({})]
    );
    send(res, 201, { status: "recorded" });
    return true;
  }

  return false;
};
