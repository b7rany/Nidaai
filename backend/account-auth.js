const crypto = require("node:crypto");

function normalizeAnswer(value) {
  return String(value || "").trim().normalize("NFKC").toLocaleLowerCase("ar");
}

function validPassword(value) {
  return typeof value === "string" && /^[0-9]{4,10}$/.test(value);
}

function configuredQuestions() {
  try {
    const parsed = JSON.parse(process.env.SECURITY_QUESTIONS_JSON || "[]");
    if (!Array.isArray(parsed)) return [];
    return parsed.filter(item =>
      item && typeof item.id === "string" && /^[a-z0-9_-]{1,32}$/.test(item.id) &&
      typeof item.label === "string" && item.label.trim().length >= 5 && item.label.trim().length <= 120
    );
  } catch {
    return [];
  }
}

function delegated(pool) {
  return pool.query(
    "SELECT enabled, enabled_at, enabled_by FROM admin_delegation WHERE id = 1"
  );
}

module.exports = {
  validPassword,
  normalizeAnswer,
  configuredQuestions,

  async bootstrap(pool, makePasswordHash) {
    await pool.query(`
      ALTER TABLE users ALTER COLUMN phone_e164 DROP NOT NULL;
      ALTER TABLE users ADD COLUMN IF NOT EXISTS public_id CHAR(3);
      ALTER TABLE users ADD COLUMN IF NOT EXISTS secret_question_id VARCHAR(32);
      ALTER TABLE users ADD COLUMN IF NOT EXISTS secret_answer_hash TEXT;
      ALTER TABLE users ADD COLUMN IF NOT EXISTS legacy_phone_account BOOLEAN NOT NULL DEFAULT FALSE;
      UPDATE users SET legacy_phone_account = TRUE WHERE phone_e164 IS NOT NULL AND public_id IS NULL;
      UPDATE users SET account_role = 'user' WHERE account_role = 'admin' AND public_id IS NULL;
      ALTER TABLE users DROP CONSTRAINT IF EXISTS users_account_role_check;
      ALTER TABLE users ADD CONSTRAINT users_account_role_check
        CHECK (account_role IN ('user', 'root_admin', 'supervisor'));
      ALTER TABLE users DROP CONSTRAINT IF EXISTS users_reserved_ids_role_check;
      ALTER TABLE users ADD CONSTRAINT users_reserved_ids_role_check
        CHECK (
          (account_role = 'user' AND (public_id IS NULL OR public_id NOT IN ('000', '999')))
          OR (account_role = 'root_admin' AND public_id = '000')
          OR (account_role = 'supervisor' AND public_id = '999')
        );
      ALTER TABLE users DROP CONSTRAINT IF EXISTS users_public_id_format_check;
      ALTER TABLE users ADD CONSTRAINT users_public_id_format_check
        CHECK (public_id IS NULL OR public_id ~ '^[0-9]{3}
      WITH numbered_legacy AS (
        SELECT id, ROW_NUMBER() OVER (ORDER BY id) AS rn
          FROM users
         WHERE public_id IS NULL AND legacy_phone_account = TRUE
         ORDER BY id
         LIMIT 998
      )
      UPDATE users u
         SET public_id = LPAD(numbered_legacy.rn::text, 3, '0')
        FROM numbered_legacy
       WHERE u.id = numbered_legacy.id;
      CREATE UNIQUE INDEX IF NOT EXISTS users_public_id_unique
        ON users(public_id) WHERE public_id IS NOT NULL;
      CREATE TABLE IF NOT EXISTS admin_delegation (
        id SMALLINT PRIMARY KEY CHECK (id = 1),
        enabled BOOLEAN NOT NULL DEFAULT FALSE,
        enabled_at TIMESTAMPTZ,
        enabled_by BIGINT REFERENCES users(id),
        revoked_at TIMESTAMPTZ,
        revoked_by BIGINT REFERENCES users(id)
      );
      INSERT INTO admin_delegation (id, enabled) VALUES (1, FALSE)
        ON CONFLICT (id) DO NOTHING;
      CREATE TABLE IF NOT EXISTS admin_audit_log (
        id BIGSERIAL PRIMARY KEY,
        actor_user_id BIGINT REFERENCES users(id) ON DELETE SET NULL,
        action VARCHAR(80) NOT NULL,
        target_public_id CHAR(3),
        details JSONB NOT NULL DEFAULT '{}'::jsonb,
        created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
      );
      CREATE INDEX IF NOT EXISTS admin_audit_log_created_idx
        ON admin_audit_log(created_at DESC);
    `);

    const initialAccounts = [
      { id: "000", role: "root_admin", env: "ROOT_ADMIN_PASSWORD", name: "المدير الرئيسي" },
      { id: "999", role: "supervisor", env: "SUPERVISOR_ADMIN_PASSWORD", name: "المشرف" }
    ];
    for (const account of initialAccounts) {
      const exists = await pool.query("SELECT id FROM users WHERE public_id = $1", [account.id]);
      if (exists.rowCount) continue;
      const password = process.env[account.env] || "";
      if (!validPassword(password)) continue;
      const hash = await makePasswordHash(password);
      await pool.query(
        "INSERT INTO users (public_id, phone_e164, display_name, password_hash, account_role) VALUES ($1, NULL, $2, $3, $4) ON CONFLICT DO NOTHING",
        [account.id, account.name, hash, account.role]
      );
    }
  },

  async handle({ req, res, url, pool, currentUser, send, readJson, makePasswordHash, checkPassword, createSession, ensureDefaultChannelMembership, authRateAllowed }) {
    const path = url.pathname;

    if (req.method === "GET" && path === "/api/v2/auth/questions") {
      return send(res, 200, { questions: configuredQuestions() });
    }

    if (req.method === "POST" && path === "/api/v2/auth/register") {
      if (!authRateAllowed(req)) return send(res, 429, { error: "محاولات كثيرة. حاول بعد قليل." });
      const body = await readJson(req);
      const name = typeof body?.display_name === "string" ? body.display_name.trim() : "";
      const password = body?.password;
      const questionId = String(body?.secret_question_id || "");
      const answer = normalizeAnswer(body?.secret_answer);
      const question = configuredQuestions().find(item => item.id === questionId);
      if (name.length < 2 || name.length > 60 || !validPassword(password) ||
          !question || answer.length < 2 || answer.length > 80) {
        return send(res, 400, { error: "تحقق من الاسم وكلمة المرور الرقمية والسؤال والإجابة السرية." });
      }

      const client = await pool.connect();
      try {
        await client.query("BEGIN");
        await client.query("SELECT pg_advisory_xact_lock(73190421)");
        const allocated = await client.query(`
          SELECT candidate::text AS public_id
            FROM generate_series(1, 998) AS seq(candidate)
           WHERE NOT EXISTS (
             SELECT 1 FROM users WHERE public_id = lpad(candidate::text, 3, '0')
           )
           ORDER BY candidate
           LIMIT 1
        `);
        if (!allocated.rowCount) {
          await client.query("ROLLBACK");
          return send(res, 503, { error: "اكتمل عدد الحسابات المتاحة حالياً." });
        }
        const publicId = allocated.rows[0].public_id.padStart(3, "0");
        const [passwordHash, answerHash] = await Promise.all([
          makePasswordHash(password),
          makePasswordHash(answer)
        ]);
        const inserted = await client.query(
          `INSERT INTO users (public_id, phone_e164, display_name, password_hash, account_role, secret_question_id, secret_answer_hash)
           VALUES ($1, NULL, $2, $3, 'user', $4, $5)
           RETURNING id, public_id, display_name, account_role`,
          [publicId, name, passwordHash, questionId, answerHash]
        );
        const token = await createSession(client, inserted.rows[0].id);
        await ensureDefaultChannelMembership(client, inserted.rows[0].id);
        await client.query("COMMIT");
        return send(res, 201, { user: inserted.rows[0], token, token_type: "Bearer" });
      } catch (error) {
        await client.query("ROLLBACK");
        if (error.code === "23505") return send(res, 409, { error: "تعذر تخصيص المعرّف. أعد المحاولة." });
        throw error;
      } finally {
        client.release();
      }
    }

    if (req.method === "POST" && path === "/api/v2/auth/login") {
      if (!authRateAllowed(req)) return send(res, 429, { error: "محاولات كثيرة. حاول بعد قليل." });
      const body = await readJson(req);
      const publicId = String(body?.public_id || "").trim();
      const password = typeof body?.password === "string" ? body.password : "";
      if (!/^[0-9]{3}$/.test(publicId) || password.length < 1 || password.length > 128) {
        return send(res, 400, { error: "المعرّف أو كلمة المرور غير صحيحة." });
      }
      const found = await pool.query(
        "SELECT id, public_id, display_name, account_role, password_hash, legacy_phone_account FROM users WHERE public_id = $1 AND is_active = TRUE",
        [publicId]
      );
      const user = found.rows[0];
      if (!user || (!user.legacy_phone_account && !validPassword(password)) || !(await checkPassword(password, user.password_hash))) {
        return send(res, 401, { error: "المعرّف أو كلمة المرور غير صحيحة." });
      }
      const client = await pool.connect();
      try {
        const token = await createSession(client, user.id);
        return send(res, 200, {
          user: { id: user.id, public_id: user.public_id, display_name: user.display_name, account_role: user.account_role },
          token, token_type: "Bearer"
        });
      } finally {
        client.release();
      }
    }


    if (req.method === "POST" && path === "/api/v2/auth/password") {
      const user = await currentUser(req);
      if (!user) return send(res, 401, { error: "يلزم تسجيل الدخول." });
      const body = await readJson(req);
      const oldPassword = typeof body?.old_password === "string" ? body.old_password : "";
      const newPassword = body?.new_password;
      if (!validPassword(newPassword)) return send(res, 400, { error: "كلمة المرور الجديدة يجب أن تكون من 4 إلى 10 أرقام." });
      const found = await pool.query("SELECT password_hash FROM users WHERE id = $1 AND is_active = TRUE", [user.id]);
      if (!found.rowCount || !(await checkPassword(oldPassword, found.rows[0].password_hash))) {
        return send(res, 401, { error: "كلمة المرور الحالية غير صحيحة." });
      }
      const hash = await makePasswordHash(newPassword);
      await pool.query("UPDATE users SET password_hash = $1, updated_at = NOW() WHERE id = $2", [hash, user.id]);
      return send(res, 200, { status: "password_changed" });
    }

    if (req.method === "POST" && path === "/api/v2/auth/recover") {
      if (!authRateAllowed(req)) return send(res, 429, { error: "محاولات كثيرة. حاول بعد قليل." });
      const body = await readJson(req);
      const publicId = String(body?.public_id || "").trim();
      const answer = normalizeAnswer(body?.secret_answer);
      const newPassword = body?.new_password;
      if (!/^[0-9]{3}$/.test(publicId) || answer.length < 2 || !validPassword(newPassword)) {
        return send(res, 400, { error: "بيانات الاستعادة غير مكتملة." });
      }
      const found = await pool.query(
        "SELECT id, secret_answer_hash FROM users WHERE public_id = $1 AND is_active = TRUE",
        [publicId]
      );
      const user = found.rows[0];
      if (!user?.secret_answer_hash || !(await checkPassword(answer, user.secret_answer_hash))) {
        return send(res, 401, { error: "تعذر التحقق من بيانات الاستعادة." });
      }
      const hash = await makePasswordHash(newPassword);
      await pool.query(
        "UPDATE users SET password_hash = $1, updated_at = NOW() WHERE id = $2",
        [hash, user.id]
      );
      await pool.query(
        "UPDATE user_sessions SET revoked_at = NOW() WHERE user_id = $1 AND revoked_at IS NULL",
        [user.id]
      );
      return send(res, 200, { status: "password_reset" });
    }


    if (req.method === "GET" && path === "/api/v2/admin/users") {
      const actor = await currentUser(req);
      if (!actor) return send(res, 401, { error: "يلزم تسجيل الدخول." });
      if (!(actor.public_id === "000" || (actor.public_id === "999" && actor.is_delegated))) {
        return send(res, 403, { error: "غير مصرح." });
      }
      const result = await pool.query(
        "SELECT public_id, display_name, account_role, is_active, created_at, updated_at FROM users WHERE public_id IS NOT NULL ORDER BY public_id"
      );
      return send(res, 200, { users: result.rows });
    }

    const userAdminMatch = path.match(/^\/api\/v2\/admin\/users\/([0-9]{3})$/);
    if (req.method === "PATCH" && userAdminMatch) {
      const actor = await currentUser(req);
      if (!actor) return send(res, 401, { error: "يلزم تسجيل الدخول." });
      const targetId = userAdminMatch[1];
      if (!(actor.public_id === "000" || (actor.public_id === "999" && actor.is_delegated))) {
        return send(res, 403, { error: "غير مصرح." });
      }
      if (targetId === "000" || targetId === "999") {
        return send(res, 403, { error: "الحسابان الإداريان المحجوزان لا يُعدّلان من هذه الشاشة." });
      }
      const body = await readJson(req);
      const updates = {};
      if (typeof body?.is_active === "boolean") updates.is_active = body.is_active;
      if (typeof body?.display_name === "string" && body.display_name.trim().length >= 2 && body.display_name.trim().length <= 60) {
        updates.display_name = body.display_name.trim();
      }
      if (!Object.keys(updates).length || Object.keys(body || {}).some(key => !["is_active", "display_name"].includes(key))) {
        return send(res, 400, { error: "لا توجد تغييرات صالحة." });
      }
      const updated = await pool.query(
        "UPDATE users SET display_name = COALESCE($1, display_name), is_active = COALESCE($2, is_active), updated_at = NOW() WHERE public_id = $3 AND account_role = 'user' RETURNING public_id, display_name, account_role, is_active",
        [updates.display_name || null, typeof updates.is_active === "boolean" ? updates.is_active : null, targetId]
      );
      if (!updated.rowCount) return send(res, 404, { error: "الحساب غير موجود." });
      await pool.query(
        "INSERT INTO admin_audit_log (actor_user_id, action, target_public_id, details) VALUES ($1, 'user_account_updated', $2, $3)",
        [actor.id, targetId, JSON.stringify(updates)]
      );
      return send(res, 200, { user: updated.rows[0] });
    }

    if (req.method === "GET" && path === "/api/v2/admin/audit") {
      const actor = await currentUser(req);
      if (!actor) return send(res, 401, { error: "يلزم تسجيل الدخول." });
      if (actor.public_id !== "000" && !(actor.public_id === "999" && actor.is_delegated)) {
        return send(res, 403, { error: "غير مصرح." });
      }
      const result = await pool.query(
        "SELECT l.action, l.target_public_id, l.details, l.created_at, u.public_id AS actor_public_id, u.display_name AS actor_name FROM admin_audit_log l LEFT JOIN users u ON u.id = l.actor_user_id ORDER BY l.created_at DESC LIMIT 200"
      );
      return send(res, 200, { entries: result.rows });
    }

    if (req.method === "POST" && path === "/api/v2/admin/delegation") {
      const actor = await currentUser(req);
      if (!actor) return send(res, 401, { error: "يلزم تسجيل الدخول." });
      if (actor.public_id !== "000" || actor.account_role !== "root_admin") {
        return send(res, 403, { error: "هذه العملية حصرية للمدير الرئيسي." });
      }
      const body = await readJson(req);
      if (typeof body?.enabled !== "boolean") return send(res, 400, { error: "حالة التفويض غير صحيحة." });
      const updated = await pool.query(
        `UPDATE admin_delegation
            SET enabled = $1,
                enabled_at = CASE WHEN $1 THEN NOW() ELSE enabled_at END,
                enabled_by = CASE WHEN $1 THEN $2 ELSE enabled_by END,
                revoked_at = CASE WHEN $1 THEN revoked_at ELSE NOW() END,
                revoked_by = CASE WHEN $1 THEN revoked_by ELSE $2 END
          WHERE id = 1
          RETURNING enabled, enabled_at, revoked_at`,
        [body.enabled, actor.id]
      );
      await pool.query(
        "INSERT INTO admin_audit_log (actor_user_id, action, target_public_id, details) VALUES ($1, $2, '999', $3)",
        [actor.id, body.enabled ? "supervisor_delegation_enabled" : "supervisor_delegation_revoked", JSON.stringify({ enabled: body.enabled })]
      );
      return send(res, 200, { delegation: updated.rows[0] });
    }

    if (req.method === "GET" && path === "/api/v2/admin/delegation") {
      const actor = await currentUser(req);
      if (!actor) return send(res, 401, { error: "يلزم تسجيل الدخول." });
      if (actor.public_id !== "000" && !(actor.public_id === "999" && actor.is_delegated)) {
        return send(res, 403, { error: "غير مصرح." });
      }
      const result = await delegated(pool);
      return send(res, 200, { delegation: result.rows[0] || { enabled: false } });
    }

    return false;
  }
};
);
      WITH numbered_legacy AS (
        SELECT id, ROW_NUMBER() OVER (ORDER BY id) AS rn
          FROM users
         WHERE public_id IS NULL AND legacy_phone_account = TRUE
         ORDER BY id
         LIMIT 998
      )
      UPDATE users u
         SET public_id = LPAD(numbered_legacy.rn::text, 3, '0')
        FROM numbered_legacy
       WHERE u.id = numbered_legacy.id;
      CREATE UNIQUE INDEX IF NOT EXISTS users_public_id_unique
        ON users(public_id) WHERE public_id IS NOT NULL;
      CREATE TABLE IF NOT EXISTS admin_delegation (
        id SMALLINT PRIMARY KEY CHECK (id = 1),
        enabled BOOLEAN NOT NULL DEFAULT FALSE,
        enabled_at TIMESTAMPTZ,
        enabled_by BIGINT REFERENCES users(id),
        revoked_at TIMESTAMPTZ,
        revoked_by BIGINT REFERENCES users(id)
      );
      INSERT INTO admin_delegation (id, enabled) VALUES (1, FALSE)
        ON CONFLICT (id) DO NOTHING;
      CREATE TABLE IF NOT EXISTS admin_audit_log (
        id BIGSERIAL PRIMARY KEY,
        actor_user_id BIGINT REFERENCES users(id) ON DELETE SET NULL,
        action VARCHAR(80) NOT NULL,
        target_public_id CHAR(3),
        details JSONB NOT NULL DEFAULT '{}'::jsonb,
        created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
      );
      CREATE INDEX IF NOT EXISTS admin_audit_log_created_idx
        ON admin_audit_log(created_at DESC);
    `);

    const initialAccounts = [
      { id: "000", role: "root_admin", env: "ROOT_ADMIN_PASSWORD", name: "المدير الرئيسي" },
      { id: "999", role: "supervisor", env: "SUPERVISOR_ADMIN_PASSWORD", name: "المشرف" }
    ];
    for (const account of initialAccounts) {
      const exists = await pool.query("SELECT id FROM users WHERE public_id = $1", [account.id]);
      if (exists.rowCount) continue;
      const password = process.env[account.env] || "";
      if (!validPassword(password)) continue;
      const hash = await makePasswordHash(password);
      await pool.query(
        "INSERT INTO users (public_id, phone_e164, display_name, password_hash, account_role) VALUES ($1, NULL, $2, $3, $4) ON CONFLICT DO NOTHING",
        [account.id, account.name, hash, account.role]
      );
    }
  },

  async handle({ req, res, url, pool, currentUser, send, readJson, makePasswordHash, checkPassword, createSession, ensureDefaultChannelMembership, authRateAllowed }) {
    const path = url.pathname;

    if (req.method === "GET" && path === "/api/v2/auth/questions") {
      return send(res, 200, { questions: configuredQuestions() });
    }

    if (req.method === "POST" && path === "/api/v2/auth/register") {
      if (!authRateAllowed(req)) return send(res, 429, { error: "محاولات كثيرة. حاول بعد قليل." });
      const body = await readJson(req);
      const name = typeof body?.display_name === "string" ? body.display_name.trim() : "";
      const password = body?.password;
      const questionId = String(body?.secret_question_id || "");
      const answer = normalizeAnswer(body?.secret_answer);
      const question = configuredQuestions().find(item => item.id === questionId);
      if (name.length < 2 || name.length > 60 || !validPassword(password) ||
          !question || answer.length < 2 || answer.length > 80) {
        return send(res, 400, { error: "تحقق من الاسم وكلمة المرور الرقمية والسؤال والإجابة السرية." });
      }

      const client = await pool.connect();
      try {
        await client.query("BEGIN");
        await client.query("SELECT pg_advisory_xact_lock(73190421)");
        const allocated = await client.query(`
          SELECT candidate::text AS public_id
            FROM generate_series(1, 998) AS seq(candidate)
           WHERE NOT EXISTS (
             SELECT 1 FROM users WHERE public_id = lpad(candidate::text, 3, '0')
           )
           ORDER BY candidate
           LIMIT 1
        `);
        if (!allocated.rowCount) {
          await client.query("ROLLBACK");
          return send(res, 503, { error: "اكتمل عدد الحسابات المتاحة حالياً." });
        }
        const publicId = allocated.rows[0].public_id.padStart(3, "0");
        const [passwordHash, answerHash] = await Promise.all([
          makePasswordHash(password),
          makePasswordHash(answer)
        ]);
        const inserted = await client.query(
          `INSERT INTO users (public_id, phone_e164, display_name, password_hash, account_role, secret_question_id, secret_answer_hash)
           VALUES ($1, NULL, $2, $3, 'user', $4, $5)
           RETURNING id, public_id, display_name, account_role`,
          [publicId, name, passwordHash, questionId, answerHash]
        );
        const token = await createSession(client, inserted.rows[0].id);
        await ensureDefaultChannelMembership(client, inserted.rows[0].id);
        await client.query("COMMIT");
        return send(res, 201, { user: inserted.rows[0], token, token_type: "Bearer" });
      } catch (error) {
        await client.query("ROLLBACK");
        if (error.code === "23505") return send(res, 409, { error: "تعذر تخصيص المعرّف. أعد المحاولة." });
        throw error;
      } finally {
        client.release();
      }
    }

    if (req.method === "POST" && path === "/api/v2/auth/login") {
      if (!authRateAllowed(req)) return send(res, 429, { error: "محاولات كثيرة. حاول بعد قليل." });
      const body = await readJson(req);
      const publicId = String(body?.public_id || "").trim();
      const password = typeof body?.password === "string" ? body.password : "";
      if (!/^[0-9]{3}$/.test(publicId) || password.length < 1 || password.length > 128) {
        return send(res, 400, { error: "المعرّف أو كلمة المرور غير صحيحة." });
      }
      const found = await pool.query(
        "SELECT id, public_id, display_name, account_role, password_hash, legacy_phone_account FROM users WHERE public_id = $1 AND is_active = TRUE",
        [publicId]
      );
      const user = found.rows[0];
      if (!user || (!user.legacy_phone_account && !validPassword(password)) || !(await checkPassword(password, user.password_hash))) {
        return send(res, 401, { error: "المعرّف أو كلمة المرور غير صحيحة." });
      }
      const client = await pool.connect();
      try {
        const token = await createSession(client, user.id);
        return send(res, 200, {
          user: { id: user.id, public_id: user.public_id, display_name: user.display_name, account_role: user.account_role },
          token, token_type: "Bearer"
        });
      } finally {
        client.release();
      }
    }


    if (req.method === "POST" && path === "/api/v2/auth/password") {
      const user = await currentUser(req);
      if (!user) return send(res, 401, { error: "يلزم تسجيل الدخول." });
      const body = await readJson(req);
      const oldPassword = typeof body?.old_password === "string" ? body.old_password : "";
      const newPassword = body?.new_password;
      if (!validPassword(newPassword)) return send(res, 400, { error: "كلمة المرور الجديدة يجب أن تكون من 4 إلى 10 أرقام." });
      const found = await pool.query("SELECT password_hash FROM users WHERE id = $1 AND is_active = TRUE", [user.id]);
      if (!found.rowCount || !(await checkPassword(oldPassword, found.rows[0].password_hash))) {
        return send(res, 401, { error: "كلمة المرور الحالية غير صحيحة." });
      }
      const hash = await makePasswordHash(newPassword);
      await pool.query("UPDATE users SET password_hash = $1, updated_at = NOW() WHERE id = $2", [hash, user.id]);
      return send(res, 200, { status: "password_changed" });
    }

    if (req.method === "POST" && path === "/api/v2/auth/recover") {
      if (!authRateAllowed(req)) return send(res, 429, { error: "محاولات كثيرة. حاول بعد قليل." });
      const body = await readJson(req);
      const publicId = String(body?.public_id || "").trim();
      const answer = normalizeAnswer(body?.secret_answer);
      const newPassword = body?.new_password;
      if (!/^[0-9]{3}$/.test(publicId) || answer.length < 2 || !validPassword(newPassword)) {
        return send(res, 400, { error: "بيانات الاستعادة غير مكتملة." });
      }
      const found = await pool.query(
        "SELECT id, secret_answer_hash FROM users WHERE public_id = $1 AND is_active = TRUE",
        [publicId]
      );
      const user = found.rows[0];
      if (!user?.secret_answer_hash || !(await checkPassword(answer, user.secret_answer_hash))) {
        return send(res, 401, { error: "تعذر التحقق من بيانات الاستعادة." });
      }
      const hash = await makePasswordHash(newPassword);
      await pool.query(
        "UPDATE users SET password_hash = $1, updated_at = NOW() WHERE id = $2",
        [hash, user.id]
      );
      await pool.query(
        "UPDATE user_sessions SET revoked_at = NOW() WHERE user_id = $1 AND revoked_at IS NULL",
        [user.id]
      );
      return send(res, 200, { status: "password_reset" });
    }


    if (req.method === "GET" && path === "/api/v2/admin/users") {
      const actor = await currentUser(req);
      if (!actor) return send(res, 401, { error: "يلزم تسجيل الدخول." });
      if (!(actor.public_id === "000" || (actor.public_id === "999" && actor.is_delegated))) {
        return send(res, 403, { error: "غير مصرح." });
      }
      const result = await pool.query(
        "SELECT public_id, display_name, account_role, is_active, created_at, updated_at FROM users WHERE public_id IS NOT NULL ORDER BY public_id"
      );
      return send(res, 200, { users: result.rows });
    }

    const userAdminMatch = path.match(/^\/api\/v2\/admin\/users\/([0-9]{3})$/);
    if (req.method === "PATCH" && userAdminMatch) {
      const actor = await currentUser(req);
      if (!actor) return send(res, 401, { error: "يلزم تسجيل الدخول." });
      const targetId = userAdminMatch[1];
      if (!(actor.public_id === "000" || (actor.public_id === "999" && actor.is_delegated))) {
        return send(res, 403, { error: "غير مصرح." });
      }
      if (targetId === "000" || targetId === "999") {
        return send(res, 403, { error: "الحسابان الإداريان المحجوزان لا يُعدّلان من هذه الشاشة." });
      }
      const body = await readJson(req);
      const updates = {};
      if (typeof body?.is_active === "boolean") updates.is_active = body.is_active;
      if (typeof body?.display_name === "string" && body.display_name.trim().length >= 2 && body.display_name.trim().length <= 60) {
        updates.display_name = body.display_name.trim();
      }
      if (!Object.keys(updates).length || Object.keys(body || {}).some(key => !["is_active", "display_name"].includes(key))) {
        return send(res, 400, { error: "لا توجد تغييرات صالحة." });
      }
      const updated = await pool.query(
        "UPDATE users SET display_name = COALESCE($1, display_name), is_active = COALESCE($2, is_active), updated_at = NOW() WHERE public_id = $3 AND account_role = 'user' RETURNING public_id, display_name, account_role, is_active",
        [updates.display_name || null, typeof updates.is_active === "boolean" ? updates.is_active : null, targetId]
      );
      if (!updated.rowCount) return send(res, 404, { error: "الحساب غير موجود." });
      await pool.query(
        "INSERT INTO admin_audit_log (actor_user_id, action, target_public_id, details) VALUES ($1, 'user_account_updated', $2, $3)",
        [actor.id, targetId, JSON.stringify(updates)]
      );
      return send(res, 200, { user: updated.rows[0] });
    }

    if (req.method === "GET" && path === "/api/v2/admin/audit") {
      const actor = await currentUser(req);
      if (!actor) return send(res, 401, { error: "يلزم تسجيل الدخول." });
      if (actor.public_id !== "000" && !(actor.public_id === "999" && actor.is_delegated)) {
        return send(res, 403, { error: "غير مصرح." });
      }
      const result = await pool.query(
        "SELECT l.action, l.target_public_id, l.details, l.created_at, u.public_id AS actor_public_id, u.display_name AS actor_name FROM admin_audit_log l LEFT JOIN users u ON u.id = l.actor_user_id ORDER BY l.created_at DESC LIMIT 200"
      );
      return send(res, 200, { entries: result.rows });
    }

    if (req.method === "POST" && path === "/api/v2/admin/delegation") {
      const actor = await currentUser(req);
      if (!actor) return send(res, 401, { error: "يلزم تسجيل الدخول." });
      if (actor.public_id !== "000" || actor.account_role !== "root_admin") {
        return send(res, 403, { error: "هذه العملية حصرية للمدير الرئيسي." });
      }
      const body = await readJson(req);
      if (typeof body?.enabled !== "boolean") return send(res, 400, { error: "حالة التفويض غير صحيحة." });
      const updated = await pool.query(
        `UPDATE admin_delegation
            SET enabled = $1,
                enabled_at = CASE WHEN $1 THEN NOW() ELSE enabled_at END,
                enabled_by = CASE WHEN $1 THEN $2 ELSE enabled_by END,
                revoked_at = CASE WHEN $1 THEN revoked_at ELSE NOW() END,
                revoked_by = CASE WHEN $1 THEN revoked_by ELSE $2 END
          WHERE id = 1
          RETURNING enabled, enabled_at, revoked_at`,
        [body.enabled, actor.id]
      );
      await pool.query(
        "INSERT INTO admin_audit_log (actor_user_id, action, target_public_id, details) VALUES ($1, $2, '999', $3)",
        [actor.id, body.enabled ? "supervisor_delegation_enabled" : "supervisor_delegation_revoked", JSON.stringify({ enabled: body.enabled })]
      );
      return send(res, 200, { delegation: updated.rows[0] });
    }

    if (req.method === "GET" && path === "/api/v2/admin/delegation") {
      const actor = await currentUser(req);
      if (!actor) return send(res, 401, { error: "يلزم تسجيل الدخول." });
      if (actor.public_id !== "000" && !(actor.public_id === "999" && actor.is_delegated)) {
        return send(res, 403, { error: "غير مصرح." });
      }
      const result = await delegated(pool);
      return send(res, 200, { delegation: result.rows[0] || { enabled: false } });
    }

    return false;
  }
};
