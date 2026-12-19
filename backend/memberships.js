const crypto = require("node:crypto");

function hashToken(token) {
  return crypto.createHash("sha256").update(token).digest("hex");
}

function authenticated(user) {
  return Boolean(user && user.id);
}

module.exports = async function handleMembershipRoute({ req, res, url, pool, currentUser, send, readJson }) {
  const path = url.pathname;

  if (req.method === "GET" && path === "/api/v1/me/channels") {
    const user = await currentUser(req);
    if (!authenticated(user)) {
      send(res, 401, { error: "يلزم تسجيل الدخول." });
      return true;
    }
    const result = await pool.query(
      `SELECT c.id, c.code, c.name, c.kind, c.visibility, m.role, m.joined_at
         FROM channel_members m
         JOIN channels c ON c.id = m.channel_id
        WHERE m.user_id = $1 AND c.is_active = TRUE
        ORDER BY c.code`,
      [user.id]
    );
    send(res, 200, { channels: result.rows });
    return true;
  }

  if (req.method === "POST" && path === "/api/v1/channels/private") {
    const user = await currentUser(req);
    if (!authenticated(user)) {
      send(res, 401, { error: "يلزم تسجيل الدخول." });
      return true;
    }
    const body = await readJson(req);
    const name = typeof body?.name === "string" ? body.name.trim() : "";
    if (name.length < 2 || name.length > 60) {
      send(res, 400, { error: "اسم القناة يجب أن يكون بين حرفين و60 حرفاً." });
      return true;
    }
    const client = await pool.connect();
    try {
      await client.query("BEGIN");
      let created = null;
      for (let attempt = 0; attempt < 30; attempt += 1) {
        await client.query("SAVEPOINT channel_code_attempt");
        const code = String(100 + crypto.randomInt(0, 900));
        try {
          const result = await client.query(
            `INSERT INTO channels (code, name, kind, visibility, owner_id)
             VALUES ($1, $2, 'private', 'private', $3)
             RETURNING id, code, name, kind, visibility`,
            [code, name, user.id]
          );
          created = result.rows[0];
          await client.query("RELEASE SAVEPOINT channel_code_attempt");
          break;
        } catch (error) {
          if (error.code !== "23505") throw error;
          await client.query("ROLLBACK TO SAVEPOINT channel_code_attempt");
          await client.query("RELEASE SAVEPOINT channel_code_attempt");
        }
      }
      if (!created) {
        await client.query("ROLLBACK");
        send(res, 503, { error: "تعذر تخصيص رقم قناة الآن. حاول مجدداً." });
        return true;
      }
      await client.query(
        "INSERT INTO channel_members (channel_id, user_id, role) VALUES ($1, $2, 'owner')",
        [created.id, user.id]
      );
      await client.query(
        "INSERT INTO user_activity (user_id, event_type, channel_code) VALUES ($1, 'channel_joined', $2)",
        [user.id, created.code]
      );
      await client.query("COMMIT");
      send(res, 201, { channel: created });
      return true;
    } catch (error) {
      await client.query("ROLLBACK");
      throw error;
    } finally {
      client.release();
    }
  }

  const joinMatch = path.match(/^\/api\/v1\/channels\/([0-9]{3})\/join$/);
  if (req.method === "POST" && joinMatch) {
    const user = await currentUser(req);
    if (!authenticated(user)) {
      send(res, 401, { error: "يلزم تسجيل الدخول." });
      return true;
    }
    const channel = await pool.query(
      "SELECT id, code, name, kind, visibility FROM channels WHERE code = $1 AND is_active = TRUE",
      [joinMatch[1]]
    );
    if (!channel.rowCount) {
      send(res, 404, { error: "القناة غير موجودة أو غير نشطة." });
      return true;
    }
    if (channel.rows[0].visibility !== "public") {
      send(res, 403, { error: "هذه قناة خاصة. يلزمك رابط دعوة صالح." });
      return true;
    }
    const result = await pool.query(
      `INSERT INTO channel_members (channel_id, user_id, role)
       VALUES ($1, $2, 'member')
       ON CONFLICT (channel_id, user_id) DO NOTHING
       RETURNING channel_id`,
      [channel.rows[0].id, user.id]
    );
    if (result.rowCount) {
      await pool.query(
        "INSERT INTO user_activity (user_id, event_type, channel_code) VALUES ($1, 'channel_joined', $2)",
        [user.id, joinMatch[1]]
      );
    }
    send(res, 200, { status: result.rowCount ? "joined" : "already_member", channel: channel.rows[0] });
    return true;
  }

  const leaveMatch = path.match(/^\/api\/v1\/channels\/([0-9]{3})\/leave$/);
  if (req.method === "POST" && leaveMatch) {
    const user = await currentUser(req);
    if (!authenticated(user)) {
      send(res, 401, { error: "يلزم تسجيل الدخول." });
      return true;
    }
    const membership = await pool.query(
      `SELECT c.id, c.name, c.owner_id, m.role
         FROM channels c
         JOIN channel_members m ON m.channel_id = c.id
        WHERE c.code = $1 AND c.is_active = TRUE AND m.user_id = $2`,
      [leaveMatch[1], user.id]
    );
    if (!membership.rowCount) {
      send(res, 404, { error: "أنت لست عضواً في هذه القناة." });
      return true;
    }
    const channel = membership.rows[0];
    if (channel.role === "owner") {
      send(res, 409, { error: "لا يمكن لمالك القناة مغادرتها قبل نقل الملكية أو إغلاق القناة." });
      return true;
    }
    const client = await pool.connect();
    try {
      await client.query("BEGIN");
      await client.query("DELETE FROM channel_members WHERE channel_id = $1 AND user_id = $2", [channel.id, user.id]);
      await client.query(
        "UPDATE voice_sessions SET ended_at = NOW(), duration_seconds = GREATEST(0, FLOOR(EXTRACT(EPOCH FROM (NOW() - started_at)))::int) WHERE user_id = $1 AND channel_id = $2 AND ended_at IS NULL",
        [user.id, channel.id]
      );
      await client.query("DELETE FROM voice_presence WHERE user_id = $1 AND channel_id = $2", [user.id, channel.id]);
      await client.query(
        "INSERT INTO user_activity (user_id, event_type, channel_code) VALUES ($1, 'channel_left', $2)",
        [user.id, leaveMatch[1]]
      );
      if (channel.owner_id && channel.owner_id !== user.id) {
        await client.query(
          "INSERT INTO user_notifications (user_id, notification_type, title, body) VALUES ($1, 'channel_member_left', 'غادر عضو قناتك', $2)",
          [channel.owner_id, user.display_name + " غادر " + channel.name]
        );
      }
      await client.query("COMMIT");
      send(res, 200, { status: "left", channel_code: leaveMatch[1] });
    } catch (error) {
      await client.query("ROLLBACK");
      throw error;
    } finally {
      client.release();
    }
    return true;
  }

  const invitationMatch = path.match(/^\/api\/v1\/channels\/([0-9]{3})\/invitations$/);
  if (req.method === "POST" && invitationMatch) {
    const user = await currentUser(req);
    if (!authenticated(user)) {
      send(res, 401, { error: "يلزم تسجيل الدخول." });
      return true;
    }
    const body = await readJson(req);
    const expiresHours = body?.expires_in_hours === undefined ? 24 : Number(body.expires_in_hours);
    const maxUses = body?.max_uses === undefined ? 1 : Number(body.max_uses);
    if (!Number.isInteger(expiresHours) || expiresHours < 1 || expiresHours > 168 ||
        !Number.isInteger(maxUses) || maxUses < 1 || maxUses > 1000) {
      send(res, 400, { error: "مدة الدعوة من ساعة إلى 7 أيام، وعدد الاستخدامات من 1 إلى 1000." });
      return true;
    }
    const access = await pool.query(
      `SELECT c.id, c.visibility, m.role
         FROM channels c
         JOIN channel_members m ON m.channel_id = c.id
        WHERE c.code = $1 AND m.user_id = $2 AND c.is_active = TRUE`,
      [invitationMatch[1], user.id]
    );
    if (!access.rowCount || access.rows[0].visibility !== "private" ||
        !["owner", "moderator"].includes(access.rows[0].role)) {
      send(res, 403, { error: "إنشاء الدعوات متاح لمالك القناة أو المشرف فقط." });
      return true;
    }
    const token = crypto.randomBytes(32).toString("base64url");
    const tokenHash = hashToken(token);
    await pool.query(
      `INSERT INTO channel_invitations
         (channel_id, token_hash, created_by, expires_at, max_uses)
       VALUES ($1, $2, $3, NOW() + ($4 * INTERVAL '1 hour'), $5)`,
      [access.rows[0].id, tokenHash, user.id, expiresHours, maxUses]
    );
    send(res, 201, { invitation: { token, expires_in_hours: expiresHours, max_uses: maxUses } });
    return true;
  }

  if (req.method === "POST" && path === "/api/v1/invitations/redeem") {
    const user = await currentUser(req);
    if (!authenticated(user)) {
      send(res, 401, { error: "يلزم تسجيل الدخول." });
      return true;
    }
    const body = await readJson(req);
    const token = typeof body?.token === "string" ? body.token.trim() : "";
    if (!/^[A-Za-z0-9_-]{40,60}$/.test(token)) {
      send(res, 400, { error: "رمز الدعوة غير صحيح." });
      return true;
    }
    const client = await pool.connect();
    try {
      await client.query("BEGIN");
      const invitation = await client.query(
        `SELECT i.id, i.channel_id, i.expires_at, i.max_uses, i.uses_count,
                c.code, c.name, c.kind, c.visibility, c.owner_id, c.is_active AS channel_active
           FROM channel_invitations i
           JOIN channels c ON c.id = i.channel_id
          WHERE i.token_hash = $1 AND i.revoked_at IS NULL
          FOR UPDATE OF i`,
        [hashToken(token)]
      );
      if (!invitation.rowCount || new Date(invitation.rows[0].expires_at) <= new Date() ||
          invitation.rows[0].uses_count >= invitation.rows[0].max_uses ||
          invitation.rows[0].visibility !== "private") {
        await client.query("ROLLBACK");
        send(res, 404, { error: "الدعوة غير صالحة أو منتهية أو استُنفدت." });
        return true;
      }
      const invite = invitation.rows[0];
      if (invite.channel_active === false) {
        await client.query("ROLLBACK");
        send(res, 404, { error: "القناة غير متاحة." });
        return true;
      }
      const existing = await client.query(
        "SELECT 1 FROM channel_members WHERE channel_id = $1 AND user_id = $2",
        [invite.channel_id, user.id]
      );
      if (existing.rowCount) {
        await client.query("COMMIT");
        send(res, 200, { status: "already_member", channel: { code: invite.code, name: invite.name } });
        return true;
      }
      await client.query(
        "INSERT INTO channel_members (channel_id, user_id, role) VALUES ($1, $2, 'member')",
        [invite.channel_id, user.id]
      );
      await client.query(
        "UPDATE channel_invitations SET uses_count = uses_count + 1 WHERE id = $1",
        [invite.id]
      );
      await client.query(
        "INSERT INTO user_activity (user_id, event_type, channel_code) VALUES ($1, 'channel_joined', $2)",
        [user.id, invite.code]
      );
      if (invite.owner_id && invite.owner_id !== user.id) {
        await client.query(
          "INSERT INTO user_notifications (user_id, notification_type, title, body) VALUES ($1, 'channel_member_joined', 'انضم عضو جديد إلى قناتك', $2)",
          [invite.owner_id, user.display_name + " انضم إلى " + invite.name]
        );
      }
      await client.query("COMMIT");
      send(res, 200, { status: "joined", channel: { code: invite.code, name: invite.name } });
      return true;
    } catch (error) {
      await client.query("ROLLBACK");
      throw error;
    } finally {
      client.release();
    }
  }

  return false;
};
