module.exports = async function handleMessageRoute({ req, res, url, pool, currentUser, send, readJson }) {
  const match = url.pathname.match(/^\/api\/v1\/channels\/([0-9]{3})\/messages$/);
  if (!match) return false;

  const user = await currentUser(req);
  if (!user) {
    send(res, 401, { error: "يلزم تسجيل الدخول." });
    return true;
  }

  const channel = await pool.query(
    `SELECT c.id
       FROM channels c
       JOIN channel_members m ON m.channel_id = c.id
      WHERE c.code = $1 AND c.is_active = TRUE AND m.user_id = $2`,
    [match[1], user.id]
  );
  if (!channel.rowCount) {
    send(res, 403, { error: "يجب أن تكون عضواً في القناة لعرض المحادثة أو إرسال رسالة." });
    return true;
  }

  if (req.method === "GET") {
    const afterRaw = url.searchParams.get("after") || "0";
    const after = Number(afterRaw);
    if (!Number.isSafeInteger(after) || after < 0) {
      send(res, 400, { error: "مؤشر الرسائل غير صحيح." });
      return true;
    }
    const result = await pool.query(
      `SELECT msg.id, msg.body, msg.created_at,
              u.display_name AS sender_name, u.public_id AS sender_public_id
         FROM channel_messages msg
         JOIN users u ON u.id = msg.user_id
        WHERE msg.channel_id = $1 AND msg.id > $2
        ORDER BY msg.id ASC
        LIMIT 50`,
      [channel.rows[0].id, after]
    );
    send(res, 200, { messages: result.rows });
    return true;
  }

  if (req.method === "POST") {
    const body = await readJson(req);
    const message = typeof body?.body === "string" ? body.body.trim() : "";
    if (!message || message.length > 2000) {
      send(res, 400, { error: "يجب أن تكون الرسالة بين حرف واحد و2000 حرف." });
      return true;
    }
    const client = await pool.connect();
    let result;
    try {
      await client.query("BEGIN");
      result = await client.query(
        `INSERT INTO channel_messages (channel_id, user_id, body)
         VALUES ($1, $2, $3)
         RETURNING id, body, created_at`,
        [channel.rows[0].id, user.id, message]
      );
      await client.query(
        "INSERT INTO user_activity (user_id, event_type, channel_code) VALUES ($1, 'message_sent', $2)",
        [user.id, match[1]]
      );
      await client.query(
        `INSERT INTO user_notifications (user_id, notification_type, title, body)
         SELECT m.user_id, 'channel_message', 'رسالة جديدة في ' || c.name, $2
           FROM channel_members m
           JOIN channels c ON c.id = m.channel_id
          WHERE m.channel_id = $1 AND m.user_id <> $3
            AND EXISTS (SELECT 1 FROM users u WHERE u.id = m.user_id AND u.is_active = TRUE)`,
        [channel.rows[0].id, user.display_name + ": " + message.slice(0, 350), user.id]
      );
      await client.query("COMMIT");
    } catch (error) {
      await client.query("ROLLBACK");
      throw error;
    } finally {
      client.release();
    }
    send(res, 201, {
      message: {
        ...result.rows[0],
        sender_name: user.display_name,
        sender_public_id: user.public_id
      }
    });
    return true;
  }

  send(res, 405, { error: "طريقة الطلب غير مدعومة." });
  return true;
};
