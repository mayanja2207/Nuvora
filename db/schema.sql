CREATE TABLE IF NOT EXISTS users (
  id UUID PRIMARY KEY,
  username VARCHAR(32) UNIQUE,
  nickname VARCHAR(32) NOT NULL,
  token_hash CHAR(64) NOT NULL UNIQUE,
  phone_number VARCHAR(16),
  email_address VARCHAR(254),
  banned BOOLEAN NOT NULL DEFAULT FALSE,
  terms_accepted_at TIMESTAMPTZ,
  privacy_accepted_at TIMESTAMPTZ,
  guidelines_accepted_at TIMESTAMPTZ,
  created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
  last_seen_at TIMESTAMPTZ
);

ALTER TABLE users ADD COLUMN IF NOT EXISTS username VARCHAR(32);
ALTER TABLE users ADD COLUMN IF NOT EXISTS terms_accepted_at TIMESTAMPTZ;
ALTER TABLE users ADD COLUMN IF NOT EXISTS privacy_accepted_at TIMESTAMPTZ;
ALTER TABLE users ADD COLUMN IF NOT EXISTS guidelines_accepted_at TIMESTAMPTZ;
ALTER TABLE users ADD COLUMN IF NOT EXISTS password_hash TEXT;
ALTER TABLE users ADD COLUMN IF NOT EXISTS phone_number VARCHAR(16);
ALTER TABLE users ADD COLUMN IF NOT EXISTS email_address VARCHAR(254);
ALTER TABLE users ADD COLUMN IF NOT EXISTS profile_photo_type VARCHAR(40);
ALTER TABLE users ADD COLUMN IF NOT EXISTS profile_photo_data BYTEA;
ALTER TABLE users ADD COLUMN IF NOT EXISTS show_last_seen BOOLEAN NOT NULL DEFAULT TRUE;
ALTER TABLE users ADD COLUMN IF NOT EXISTS native_public_key TEXT;
UPDATE users SET username = 'member' || LEFT(REPLACE(id::text, '-', ''), 25) || '7'
  WHERE username IS NULL;
CREATE UNIQUE INDEX IF NOT EXISTS users_username_unique_idx ON users (LOWER(username));
CREATE UNIQUE INDEX IF NOT EXISTS users_phone_number_unique_idx
  ON users (phone_number) WHERE phone_number IS NOT NULL;
CREATE UNIQUE INDEX IF NOT EXISTS users_email_address_unique_idx
  ON users (LOWER(email_address)) WHERE email_address IS NOT NULL;

CREATE TABLE IF NOT EXISTS chat_groups (
  id UUID PRIMARY KEY,
  name VARCHAR(48) NOT NULL,
  photo_type VARCHAR(40) NOT NULL,
  photo_data BYTEA NOT NULL,
  owner_id UUID NOT NULL REFERENCES users(id),
  created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS group_members (
  group_id UUID NOT NULL REFERENCES chat_groups(id) ON DELETE CASCADE,
  user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  joined_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
  PRIMARY KEY (group_id, user_id)
);

CREATE TABLE IF NOT EXISTS channels (
  id UUID PRIMARY KEY,
  name VARCHAR(48) NOT NULL,
  description VARCHAR(500) NOT NULL DEFAULT '',
  is_public BOOLEAN NOT NULL DEFAULT TRUE,
  owner_id UUID NOT NULL REFERENCES users(id),
  created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS channel_subscriptions (
  channel_id UUID NOT NULL REFERENCES channels(id) ON DELETE CASCADE,
  user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  role VARCHAR(12) NOT NULL DEFAULT 'subscriber' CHECK (role IN ('owner', 'admin', 'subscriber')),
  joined_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
  PRIMARY KEY (channel_id, user_id)
);

CREATE TABLE IF NOT EXISTS group_messages (
  id UUID PRIMARY KEY,
  group_id UUID NOT NULL REFERENCES chat_groups(id) ON DELETE CASCADE,
  sender_id UUID NOT NULL REFERENCES users(id),
  body VARCHAR(2000),
  kind VARCHAR(8) NOT NULL DEFAULT 'text' CHECK (kind IN ('text', 'image', 'voice', 'video')),
  media_type VARCHAR(40),
  media_data BYTEA,
  created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS messages (
  id UUID PRIMARY KEY,
  sender_id UUID NOT NULL REFERENCES users(id),
  recipient_id UUID NOT NULL REFERENCES users(id),
  body VARCHAR(2000),
  kind VARCHAR(8) NOT NULL DEFAULT 'text' CHECK (kind IN ('text', 'image', 'voice', 'video')),
  media_type VARCHAR(40),
  media_data BYTEA,
  created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

ALTER TABLE messages ALTER COLUMN body DROP NOT NULL;
ALTER TABLE messages ADD COLUMN IF NOT EXISTS kind VARCHAR(8) NOT NULL DEFAULT 'text';
DO $$
BEGIN
  IF NOT EXISTS (
    SELECT 1 FROM pg_constraint
    WHERE conrelid = 'messages'::regclass
      AND conname = 'messages_kind_check'
      AND pg_get_constraintdef(oid) LIKE '%video%'
  ) THEN
    ALTER TABLE messages DROP CONSTRAINT IF EXISTS messages_kind_check;
    ALTER TABLE messages ADD CONSTRAINT messages_kind_check
      CHECK (kind IN ('text', 'image', 'voice', 'video'));
  END IF;
END $$;
ALTER TABLE messages ADD COLUMN IF NOT EXISTS media_type VARCHAR(40);
ALTER TABLE messages ADD COLUMN IF NOT EXISTS media_data BYTEA;

CREATE TABLE IF NOT EXISTS notifications (
  id UUID PRIMARY KEY,
  user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  body VARCHAR(500) NOT NULL,
  created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
  read_at TIMESTAMPTZ
);

CREATE TABLE IF NOT EXISTS admin_sessions (
  token_hash CHAR(64) PRIMARY KEY,
  expires_at TIMESTAMPTZ NOT NULL
);

CREATE TABLE IF NOT EXISTS password_reset_requests (
  id UUID PRIMARY KEY,
  user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  recovery_email VARCHAR(254) NOT NULL,
  details VARCHAR(1000),
  status VARCHAR(12) NOT NULL DEFAULT 'pending'
    CHECK (status IN ('pending', 'approved', 'denied', 'used')),
  reset_token_hash CHAR(64),
  token_expires_at TIMESTAMPTZ,
  created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
  reviewed_at TIMESTAMPTZ,
  recovery_phone VARCHAR(16),
  used_at TIMESTAMPTZ
);

ALTER TABLE password_reset_requests ADD COLUMN IF NOT EXISTS recovery_phone VARCHAR(16);
ALTER TABLE password_reset_requests ADD COLUMN IF NOT EXISTS used_at TIMESTAMPTZ;

CREATE TABLE IF NOT EXISTS reports (
  id UUID PRIMARY KEY,
  reporter_id UUID NOT NULL REFERENCES users(id),
  reported_user_id UUID NOT NULL REFERENCES users(id),
  body VARCHAR(2000) NOT NULL,
  status VARCHAR(12) NOT NULL DEFAULT 'open' CHECK (status IN ('open', 'replied', 'closed')),
  admin_reply VARCHAR(2000),
  created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
  replied_at TIMESTAMPTZ
);

CREATE TABLE IF NOT EXISTS native_inbox (
  id UUID PRIMARY KEY,
  sender_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  recipient_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  encrypted_envelope JSONB,
  created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
  delivered_at TIMESTAMPTZ,
  read_at TIMESTAMPTZ,
  sender_saw_delivery BOOLEAN NOT NULL DEFAULT FALSE,
  sender_saw_read BOOLEAN NOT NULL DEFAULT FALSE,
  expires_at TIMESTAMPTZ NOT NULL DEFAULT (NOW() + INTERVAL '7 days'),
  CHECK (sender_id <> recipient_id)
);

ALTER TABLE native_inbox ADD COLUMN IF NOT EXISTS conversation_id UUID;
DO $$
BEGIN
  IF NOT EXISTS (
    SELECT 1 FROM pg_constraint
    WHERE conrelid = 'native_inbox'::regclass
      AND contype = 'p'
      AND pg_get_constraintdef(oid) = 'PRIMARY KEY (id, recipient_id)'
  ) THEN
    ALTER TABLE native_inbox DROP CONSTRAINT IF EXISTS native_inbox_pkey;
    ALTER TABLE native_inbox ADD CONSTRAINT native_inbox_pkey PRIMARY KEY (id, recipient_id);
  END IF;
END $$;

CREATE INDEX IF NOT EXISTS messages_sender_recipient_created_idx
  ON messages (sender_id, recipient_id, created_at DESC);
CREATE INDEX IF NOT EXISTS messages_recipient_sender_created_idx
  ON messages (recipient_id, sender_id, created_at DESC);
CREATE INDEX IF NOT EXISTS users_last_seen_idx ON users (last_seen_at DESC);
CREATE INDEX IF NOT EXISTS group_members_user_idx ON group_members (user_id, joined_at DESC);
CREATE INDEX IF NOT EXISTS channel_subscriptions_user_idx ON channel_subscriptions (user_id, joined_at DESC);
CREATE INDEX IF NOT EXISTS channels_public_name_idx ON channels (LOWER(name)) WHERE is_public = TRUE;
CREATE INDEX IF NOT EXISTS group_messages_group_created_idx ON group_messages (group_id, created_at DESC);
CREATE INDEX IF NOT EXISTS notifications_user_unread_idx ON notifications (user_id, created_at DESC)
  WHERE read_at IS NULL;
CREATE INDEX IF NOT EXISTS reports_status_created_idx ON reports (status, created_at DESC);
CREATE INDEX IF NOT EXISTS password_reset_requests_status_created_idx
  ON password_reset_requests (status, created_at DESC);
CREATE INDEX IF NOT EXISTS native_inbox_recipient_created_idx
  ON native_inbox (recipient_id, created_at)
  WHERE encrypted_envelope IS NOT NULL;
CREATE INDEX IF NOT EXISTS native_inbox_sender_receipts_idx
  ON native_inbox (sender_id, created_at)
  WHERE delivered_at IS NOT NULL OR read_at IS NOT NULL;

CREATE TABLE IF NOT EXISTS native_files (
  id TEXT PRIMARY KEY,
  owner_id TEXT NOT NULL,
  recipient_id TEXT NOT NULL,
  data BYTEA NOT NULL,
  created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

ALTER TABLE users ADD COLUMN IF NOT EXISTS read_receipts BOOLEAN NOT NULL DEFAULT TRUE;
ALTER TABLE users ADD COLUMN IF NOT EXISTS premium BOOLEAN NOT NULL DEFAULT FALSE;
CREATE TABLE IF NOT EXISTS native_statuses (
  id TEXT PRIMARY KEY,
  user_id TEXT NOT NULL,
  body TEXT NOT NULL DEFAULT '',
  photo TEXT,
  audience TEXT[] NOT NULL DEFAULT '{}',
  created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE TABLE IF NOT EXISTS native_status_views (
  status_id TEXT NOT NULL REFERENCES native_statuses(id) ON DELETE CASCADE,
  viewer_id TEXT NOT NULL,
  PRIMARY KEY (status_id, viewer_id)
);

CREATE TABLE IF NOT EXISTS support_reports (
  id UUID PRIMARY KEY,
  user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  category VARCHAR(20) NOT NULL,
  body TEXT NOT NULL,
  status VARCHAR(20) NOT NULL DEFAULT 'New',
  reply TEXT,
  created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
  updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE INDEX IF NOT EXISTS support_reports_user_idx ON support_reports (user_id, created_at DESC);

ALTER TABLE group_members ADD COLUMN IF NOT EXISTS role VARCHAR(12) NOT NULL DEFAULT 'member';
ALTER TABLE chat_groups ADD COLUMN IF NOT EXISTS admins_only BOOLEAN NOT NULL DEFAULT FALSE;
CREATE TABLE IF NOT EXISTS admin_audit (
  id BIGSERIAL PRIMARY KEY,
  action TEXT NOT NULL,
  status INTEGER NOT NULL,
  created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS push_tokens (
  token TEXT PRIMARY KEY,
  user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE
);

ALTER TABLE native_statuses ADD COLUMN IF NOT EXISTS video TEXT;
CREATE TABLE IF NOT EXISTS communities (
  id UUID PRIMARY KEY,
  name VARCHAR(48) NOT NULL,
  description VARCHAR(280) NOT NULL DEFAULT '',
  owner_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE
);
CREATE TABLE IF NOT EXISTS community_members (
  community_id UUID NOT NULL REFERENCES communities(id) ON DELETE CASCADE,
  user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  PRIMARY KEY (community_id, user_id)
);
CREATE TABLE IF NOT EXISTS community_links (
  community_id UUID NOT NULL REFERENCES communities(id) ON DELETE CASCADE,
  kind VARCHAR(8) NOT NULL,
  target_id UUID NOT NULL,
  PRIMARY KEY (community_id, kind, target_id)
);

ALTER TABLE native_statuses ADD COLUMN IF NOT EXISTS background INTEGER NOT NULL DEFAULT 0;
CREATE TABLE IF NOT EXISTS native_blocks (
  blocker_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  blocked_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  PRIMARY KEY (blocker_id, blocked_id)
);

ALTER TABLE communities ADD COLUMN IF NOT EXISTS category VARCHAR(20) NOT NULL DEFAULT 'General';
ALTER TABLE communities ADD COLUMN IF NOT EXISTS approval BOOLEAN NOT NULL DEFAULT FALSE;
CREATE TABLE IF NOT EXISTS community_requests (
  community_id UUID NOT NULL REFERENCES communities(id) ON DELETE CASCADE,
  user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  PRIMARY KEY (community_id, user_id)
);
ALTER TABLE support_reports ADD COLUMN IF NOT EXISTS assignee VARCHAR(60);
ALTER TABLE support_reports ADD COLUMN IF NOT EXISTS note TEXT;
ALTER TABLE chat_groups ADD COLUMN IF NOT EXISTS suspended BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE channels ADD COLUMN IF NOT EXISTS suspended BOOLEAN NOT NULL DEFAULT FALSE;

ALTER TABLE admin_sessions ADD COLUMN IF NOT EXISTS role VARCHAR(12) NOT NULL DEFAULT 'owner';

ALTER TABLE users ADD COLUMN IF NOT EXISTS tier VARCHAR(10) NOT NULL DEFAULT 'free';
ALTER TABLE users ADD COLUMN IF NOT EXISTS tier_until TIMESTAMPTZ;
UPDATE users SET tier = 'elite' WHERE premium AND tier = 'free';

CREATE TABLE IF NOT EXISTS assistant_messages (
  id BIGSERIAL PRIMARY KEY,
  user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  from_admin BOOLEAN NOT NULL,
  announcement BOOLEAN NOT NULL DEFAULT FALSE,
  body TEXT NOT NULL,
  created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
  read_at TIMESTAMPTZ
);
CREATE INDEX IF NOT EXISTS assistant_user_idx ON assistant_messages (user_id, id);
CREATE TABLE IF NOT EXISTS plan_requests (
  id BIGSERIAL PRIMARY KEY,
  user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  tier VARCHAR(10) NOT NULL,
  status VARCHAR(10) NOT NULL DEFAULT 'pending',
  created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

ALTER TABLE users ADD COLUMN IF NOT EXISTS badge_tier VARCHAR(10);
ALTER TABLE users ADD COLUMN IF NOT EXISTS badge_photo_hash VARCHAR(32);
ALTER TABLE users ADD COLUMN IF NOT EXISTS previous_photo_type TEXT;
ALTER TABLE users ADD COLUMN IF NOT EXISTS previous_photo_data BYTEA;

ALTER TABLE chat_groups ADD COLUMN IF NOT EXISTS invite_code VARCHAR(64);
ALTER TABLE chat_groups ADD COLUMN IF NOT EXISTS invite_approval BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE chat_groups ADD COLUMN IF NOT EXISTS pinned_id VARCHAR(40);
ALTER TABLE channels ADD COLUMN IF NOT EXISTS pinned_id VARCHAR(40);
CREATE UNIQUE INDEX IF NOT EXISTS chat_groups_invite_idx ON chat_groups (invite_code);
CREATE TABLE IF NOT EXISTS group_join_requests (
  group_id UUID NOT NULL REFERENCES chat_groups(id) ON DELETE CASCADE,
  user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  PRIMARY KEY (group_id, user_id)
);

UPDATE users SET nickname = BTRIM(TRANSLATE(nickname, '✓✔✅☑★☆⭐👑💎🌟', '')) WHERE nickname ~ '[✓✔✅☑★☆⭐👑💎🌟]' AND CHAR_LENGTH(BTRIM(TRANSLATE(nickname, '✓✔✅☑★☆⭐👑💎🌟', ''))) >= 2;
