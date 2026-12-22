module.exports = `
CREATE TABLE IF NOT EXISTS users (
  id BIGSERIAL PRIMARY KEY,
  phone_e164 VARCHAR(16) UNIQUE
    CHECK (phone_e164 IS NULL OR phone_e164 ~ '^[+][1-9][0-9]{7,14}
  display_name VARCHAR(60) NOT NULL
    CHECK (char_length(trim(display_name)) BETWEEN 2 AND 60),
  password_hash TEXT NOT NULL,
  recovery_question VARCHAR(120),
  recovery_answer_hash TEXT,
  terms_accepted_at TIMESTAMPTZ,
  account_role VARCHAR(10) NOT NULL DEFAULT 'user'
    CHECK (account_role IN ('user', 'admin')),
  is_active BOOLEAN NOT NULL DEFAULT TRUE,
  created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
  updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

ALTER TABLE users ALTER COLUMN phone_e164 DROP NOT NULL;
ALTER TABLE users DROP CONSTRAINT IF EXISTS users_phone_e164_check;
ALTER TABLE users ADD COLUMN IF NOT EXISTS user_code CHAR(3);
DO $
BEGIN
  IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'users_phone_e164_check') THEN
    ALTER TABLE users ADD CONSTRAINT users_phone_e164_check
      CHECK (phone_e164 IS NULL OR phone_e164 ~ '^[+][1-9][0-9]{7,14}
ALTER TABLE users ADD COLUMN IF NOT EXISTS recovery_question VARCHAR(120);
ALTER TABLE users ADD COLUMN IF NOT EXISTS recovery_answer_hash TEXT;
ALTER TABLE users ADD COLUMN IF NOT EXISTS terms_accepted_at TIMESTAMPTZ;

CREATE UNIQUE INDEX IF NOT EXISTS users_user_code_unique_idx ON users (user_code) WHERE user_code IS NOT NULL;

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
  ON channels (is_active, visibility, code);`;
),
  user_code CHAR(3) UNIQUE
    CHECK (user_code IS NULL OR (user_code ~ '^[0-9]{3}
  display_name VARCHAR(60) NOT NULL
    CHECK (char_length(trim(display_name)) BETWEEN 2 AND 60),
  password_hash TEXT NOT NULL,
  recovery_question VARCHAR(120),
  recovery_answer_hash TEXT,
  terms_accepted_at TIMESTAMPTZ,
  account_role VARCHAR(10) NOT NULL DEFAULT 'user'
    CHECK (account_role IN ('user', 'admin')),
  is_active BOOLEAN NOT NULL DEFAULT TRUE,
  created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
  updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

ALTER TABLE users ADD COLUMN IF NOT EXISTS recovery_question VARCHAR(120);
ALTER TABLE users ADD COLUMN IF NOT EXISTS recovery_answer_hash TEXT;
ALTER TABLE users ADD COLUMN IF NOT EXISTS terms_accepted_at TIMESTAMPTZ;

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
  ON channels (is_active, visibility, code);`;
 AND user_code NOT IN ('000', '999'))),
  display_name VARCHAR(60) NOT NULL
    CHECK (char_length(trim(display_name)) BETWEEN 2 AND 60),
  password_hash TEXT NOT NULL,
  recovery_question VARCHAR(120),
  recovery_answer_hash TEXT,
  terms_accepted_at TIMESTAMPTZ,
  account_role VARCHAR(10) NOT NULL DEFAULT 'user'
    CHECK (account_role IN ('user', 'admin')),
  is_active BOOLEAN NOT NULL DEFAULT TRUE,
  created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
  updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

ALTER TABLE users ADD COLUMN IF NOT EXISTS recovery_question VARCHAR(120);
ALTER TABLE users ADD COLUMN IF NOT EXISTS recovery_answer_hash TEXT;
ALTER TABLE users ADD COLUMN IF NOT EXISTS terms_accepted_at TIMESTAMPTZ;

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
  ON channels (is_active, visibility, code);`;
);
  END IF;
  IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'users_user_code_check') THEN
    ALTER TABLE users ADD CONSTRAINT users_user_code_check
      CHECK (user_code IS NULL OR (user_code ~ '^[0-9]{3}
ALTER TABLE users ADD COLUMN IF NOT EXISTS recovery_question VARCHAR(120);
ALTER TABLE users ADD COLUMN IF NOT EXISTS recovery_answer_hash TEXT;
ALTER TABLE users ADD COLUMN IF NOT EXISTS terms_accepted_at TIMESTAMPTZ;

CREATE UNIQUE INDEX IF NOT EXISTS users_user_code_unique_idx ON users (user_code) WHERE user_code IS NOT NULL;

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
  ON channels (is_active, visibility, code);`;
),
  user_code CHAR(3) UNIQUE
    CHECK (user_code IS NULL OR (user_code ~ '^[0-9]{3}
  display_name VARCHAR(60) NOT NULL
    CHECK (char_length(trim(display_name)) BETWEEN 2 AND 60),
  password_hash TEXT NOT NULL,
  recovery_question VARCHAR(120),
  recovery_answer_hash TEXT,
  terms_accepted_at TIMESTAMPTZ,
  account_role VARCHAR(10) NOT NULL DEFAULT 'user'
    CHECK (account_role IN ('user', 'admin')),
  is_active BOOLEAN NOT NULL DEFAULT TRUE,
  created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
  updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

ALTER TABLE users ADD COLUMN IF NOT EXISTS recovery_question VARCHAR(120);
ALTER TABLE users ADD COLUMN IF NOT EXISTS recovery_answer_hash TEXT;
ALTER TABLE users ADD COLUMN IF NOT EXISTS terms_accepted_at TIMESTAMPTZ;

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
  ON channels (is_active, visibility, code);`;
 AND user_code NOT IN ('000', '999'))),
  display_name VARCHAR(60) NOT NULL
    CHECK (char_length(trim(display_name)) BETWEEN 2 AND 60),
  password_hash TEXT NOT NULL,
  recovery_question VARCHAR(120),
  recovery_answer_hash TEXT,
  terms_accepted_at TIMESTAMPTZ,
  account_role VARCHAR(10) NOT NULL DEFAULT 'user'
    CHECK (account_role IN ('user', 'admin')),
  is_active BOOLEAN NOT NULL DEFAULT TRUE,
  created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
  updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

ALTER TABLE users ADD COLUMN IF NOT EXISTS recovery_question VARCHAR(120);
ALTER TABLE users ADD COLUMN IF NOT EXISTS recovery_answer_hash TEXT;
ALTER TABLE users ADD COLUMN IF NOT EXISTS terms_accepted_at TIMESTAMPTZ;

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
  ON channels (is_active, visibility, code);`;
 AND user_code NOT IN ('000', '999')));
  END IF;
END $;
ALTER TABLE users ADD COLUMN IF NOT EXISTS recovery_question VARCHAR(120);
ALTER TABLE users ADD COLUMN IF NOT EXISTS recovery_answer_hash TEXT;
ALTER TABLE users ADD COLUMN IF NOT EXISTS terms_accepted_at TIMESTAMPTZ;

CREATE UNIQUE INDEX IF NOT EXISTS users_user_code_unique_idx ON users (user_code) WHERE user_code IS NOT NULL;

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
  ON channels (is_active, visibility, code);`;
),
  user_code CHAR(3) UNIQUE
    CHECK (user_code IS NULL OR (user_code ~ '^[0-9]{3}
  display_name VARCHAR(60) NOT NULL
    CHECK (char_length(trim(display_name)) BETWEEN 2 AND 60),
  password_hash TEXT NOT NULL,
  recovery_question VARCHAR(120),
  recovery_answer_hash TEXT,
  terms_accepted_at TIMESTAMPTZ,
  account_role VARCHAR(10) NOT NULL DEFAULT 'user'
    CHECK (account_role IN ('user', 'admin')),
  is_active BOOLEAN NOT NULL DEFAULT TRUE,
  created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
  updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

ALTER TABLE users ADD COLUMN IF NOT EXISTS recovery_question VARCHAR(120);
ALTER TABLE users ADD COLUMN IF NOT EXISTS recovery_answer_hash TEXT;
ALTER TABLE users ADD COLUMN IF NOT EXISTS terms_accepted_at TIMESTAMPTZ;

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
  ON channels (is_active, visibility, code);`;
 AND user_code NOT IN ('000', '999'))),
  display_name VARCHAR(60) NOT NULL
    CHECK (char_length(trim(display_name)) BETWEEN 2 AND 60),
  password_hash TEXT NOT NULL,
  recovery_question VARCHAR(120),
  recovery_answer_hash TEXT,
  terms_accepted_at TIMESTAMPTZ,
  account_role VARCHAR(10) NOT NULL DEFAULT 'user'
    CHECK (account_role IN ('user', 'admin')),
  is_active BOOLEAN NOT NULL DEFAULT TRUE,
  created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
  updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

ALTER TABLE users ADD COLUMN IF NOT EXISTS recovery_question VARCHAR(120);
ALTER TABLE users ADD COLUMN IF NOT EXISTS recovery_answer_hash TEXT;
ALTER TABLE users ADD COLUMN IF NOT EXISTS terms_accepted_at TIMESTAMPTZ;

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
  ON channels (is_active, visibility, code);`;
