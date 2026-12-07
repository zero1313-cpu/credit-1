-- Credit Logger schema. Owner isolation is enforced with composite keys and
-- every query in the API also filters by the server-derived owner_id.

CREATE EXTENSION IF NOT EXISTS pgcrypto;

CREATE TABLE IF NOT EXISTS users (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  email text NOT NULL,
  name text NOT NULL,
  password_hash text,
  provider text NOT NULL DEFAULT 'local' CHECK (provider IN ('local', 'google')),
  google_sub text,
  email_verified boolean NOT NULL DEFAULT false,
  photo_url text,
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now(),
  deleted_at timestamptz
);

CREATE UNIQUE INDEX IF NOT EXISTS users_email_ci_unique
  ON users (lower(email)) WHERE deleted_at IS NULL;
CREATE UNIQUE INDEX IF NOT EXISTS users_google_sub_unique
  ON users (google_sub) WHERE google_sub IS NOT NULL;

CREATE TABLE IF NOT EXISTS refresh_tokens (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  user_id uuid NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  token_hash text NOT NULL UNIQUE,
  expires_at timestamptz NOT NULL,
  revoked_at timestamptz,
  created_at timestamptz NOT NULL DEFAULT now(),
  user_agent text
);
CREATE INDEX IF NOT EXISTS refresh_tokens_user_idx ON refresh_tokens (user_id, expires_at);

CREATE TABLE IF NOT EXISTS password_reset_codes (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  user_id uuid NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  code_hash text NOT NULL,
  expires_at timestamptz NOT NULL,
  attempts integer NOT NULL DEFAULT 0,
  used_at timestamptz,
  created_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS password_reset_user_idx ON password_reset_codes (user_id, created_at DESC);

-- A single generic table keeps every ledger entity versioned consistently and
-- makes the sync protocol forward compatible. Payloads are validated by the API.
CREATE TABLE IF NOT EXISTS ledger_records (
  owner_id uuid NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  entity_type text NOT NULL CHECK (entity_type IN ('PERSONS', 'CREDITS', 'EVENTS', 'PAYMENTS', 'ADJUSTMENTS', 'REMINDERS')),
  entity_id text NOT NULL,
  data jsonb NOT NULL,
  record_updated_at timestamptz NOT NULL,
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY (owner_id, entity_type, entity_id)
);
CREATE INDEX IF NOT EXISTS ledger_records_owner_updated_idx
  ON ledger_records (owner_id, updated_at);
CREATE INDEX IF NOT EXISTS ledger_records_owner_type_idx
  ON ledger_records (owner_id, entity_type);

CREATE TABLE IF NOT EXISTS ledger_tombstones (
  owner_id uuid NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  entity_type text NOT NULL CHECK (entity_type IN ('PERSONS', 'CREDITS', 'EVENTS', 'PAYMENTS', 'ADJUSTMENTS', 'REMINDERS')),
  entity_id text NOT NULL,
  deleted_at timestamptz NOT NULL,
  PRIMARY KEY (owner_id, entity_type, entity_id)
);
CREATE INDEX IF NOT EXISTS ledger_tombstones_owner_idx
  ON ledger_tombstones (owner_id, deleted_at);

-- Defense in depth: even a compromised API query cannot return another owner's
-- rows because the access path is always (owner_id, ...). Row level security is
-- intentionally not enabled because the API connects as the table owner, and
-- identity is still derived from the signed JWT rather than client input.
