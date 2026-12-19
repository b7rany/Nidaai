module.exports = async function handleChannelMemberRoute({ req, res, url, pool, currentUser, send, readJson }) {
  const match = url.pathname.match(/^\/api\/v1\/channels\/([0-9]{3})\/members(?:\/([0-9]{3}))?$/);
  if (!match) return false;

  const user = await currentUser(req);
  if (!user) {
    send(res, 401, { error: "يلزم تسجيل الدخول." });
    return true;
  }

  const channelResult = await pool.query(
    `SELECT c.id, c.code, c.name, m.role AS my_role
       FROM channels c
       JOIN channel_members m ON m.channel_id = c.id
      WHERE c.code = $1 AND c.is_active = TRUE AND m.user_id = $2`,
    [match[1], user.id]
  );
  if (!channelResult.rowCount) {
    send(res, 403, { error: "يجب أن تكون عضواً في القناة لعرض أعضائها أو إدارتهم." });
    return true;
  }
  const channel = channelResult.rows[0];

  if (req.method === "GET" && !match[2]) {
    const result = await pool.query(
      `SELECT u.public_id, u.display_name, m.role, m.joined_at
         FROM channel_members m
         JOIN users u ON u.id = m.user_id
        WHERE m.channel_id = $1 AND u.is_active = TRUE
        ORDER BY CASE m.role WHEN 'owner' THEN 0 WHEN 'moderator' THEN 1 ELSE 2 END,
                 m.joined_at, u.public_id`,
      [channel.id]
    );
    const presence = await pool.query(
      "SELECT COUNT(*)::int AS count FROM voice_presence WHERE channel_id = $1 AND last_seen_at > NOW() - INTERVAL '45 seconds'",
      [channel.id]
    );
    send(res, 200, {
      channel: { code: channel.code, name: channel.name },
      my_role: channel.my_role,
      online_count: presence.rows[0].count,
      members: result.rows
    });
    return true;
  }

  if (!match[2] || !["PATCH", "DELETE"].includes(req.method)) {
    send(res, 405, { error: "طريقة الطلب غير مدعومة." });
    return true;
  }

  const target = await pool.query(
    `SELECT u.id, u.public_id, m.role
       FROM channel_members m
       JOIN users u ON u.id = m.user_id
      WHERE m.channel_id = $1 AND u.public_id = $2
      FOR UPDATE OF m`,
    [channel.id, match[2]]
  );
  if (!target.rowCount) {
    send(res, 404, { error: "العضو غير موجود في هذه القناة." });
    return true;
  }
  const member = target.rows[0];

  if (req.method === "PATCH") {
    if (channel.my_role !== "owner") {
      send(res, 403, { error: "تغيير صلاحيات الأعضاء متاح لمالك القناة فقط." });
      return true;
    }
    if (member.role === "owner") {
      send(res, 400, { error: "لا يمكن تغيير صلاحية مالك القناة من هنا." });
      return true;
    }
    const body = await readJson(req);
    const role = body?.role;
    if (!["moderator", "member"].includes(role)) {
      send(res, 400, { error: "الصلاحية المطلوبة غير صحيحة." });
      return true;
    }
    const updated = await pool.query(
      "UPDATE channel_members SET role = $1 WHERE channel_id = $2 AND user_id = $3 RETURNING role",
      [role, channel.id, member.id]
    );
    await pool.query(
      "INSERT INTO user_notifications (user_id, notification_type, title, body) VALUES ($1, 'channel_role_changed', 'تم تحديث صلاحيتك في قناة', $2)",
      [member.id, role === "moderator" ? "تم تعيينك مشرفاً في قناة " + channel.name : "تم إلغاء صلاحية الإشراف في قناة " + channel.name]
    );
    await pool.query(
      "INSERT INTO user_activity (user_id, event_type, channel_code, metadata) VALUES ($1, 'channel_member_role_changed', $2, $3)",
      [user.id, channel.code, JSON.stringify({ target_public_id: member.public_id, role })]
    );
    send(res, 200, { public_id: member.public_id, role: updated.rows[0].role });
    return true;
  }

  if (member.role === "owner") {
    send(res, 400, { error: "لا يمكن إزالة مالك القناة." });
    return true;
  }
  if (channel.my_role !== "owner" && !(channel.my_role === "moderator" && member.role === "member")) {
    send(res, 403, { error: "لا تملك صلاحية إزالة هذا العضو." });
    return true;
  }
  await pool.query(
    "DELETE FROM channel_members WHERE channel_id = $1 AND user_id = $2",
    [channel.id, member.id]
  );
  await pool.query(
    "INSERT INTO user_notifications (user_id, notification_type, title, body) VALUES ($1, 'channel_member_removed', 'تمت إزالتك من قناة', $2)",
    [member.id, "لم تعد عضواً في قناة " + channel.name]
  );
  await pool.query(
    "INSERT INTO user_activity (user_id, event_type, channel_code, metadata) VALUES ($1, 'channel_member_removed', $2, $3)",
    [user.id, channel.code, JSON.stringify({ target_public_id: member.public_id })]
  );
  send(res, 200, { status: "removed", public_id: member.public_id });
  return true;
};
