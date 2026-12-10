-- 0017: Remaining E2EE surfaces — profile pics, statuses, polls private votes, calls SFrame
-- Additive only. Safe to re-run: CREATE TABLE IF NOT EXISTS + ALTER TABLE ignore duplicate-column.
-- Old plaintext data remains readable; new E2EE data stored alongside.

-- Profile pictures E2EE: per-user profile key distributed via pairwise envelopes
CREATE TABLE IF NOT EXISTS profile_key_envelopes (
  owner_id               TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  recipient_id           TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  envelope               TEXT NOT NULL,
  recipient_identity_key TEXT NOT NULL,
  created_at             TEXT NOT NULL DEFAULT (datetime('now')),
  PRIMARY KEY (owner_id, recipient_id)
);
CREATE INDEX IF NOT EXISTS idx_profile_key_envelopes_recipient ON profile_key_envelopes(recipient_id);

-- Statuses E2EE: per-status key
CREATE TABLE IF NOT EXISTS status_key_envelopes (
  status_id              TEXT NOT NULL REFERENCES statuses(id) ON DELETE CASCADE,
  owner_id               TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  recipient_id           TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  envelope               TEXT NOT NULL,
  recipient_identity_key TEXT NOT NULL,
  created_at             TEXT NOT NULL DEFAULT (datetime('now')),
  PRIMARY KEY (status_id, recipient_id)
);
CREATE INDEX IF NOT EXISTS idx_status_key_envelopes_recipient ON status_key_envelopes(recipient_id);
CREATE INDEX IF NOT EXISTS idx_status_key_envelopes_status ON status_key_envelopes(status_id);

-- Polls E2EE: per-poll key for private votes
CREATE TABLE IF NOT EXISTS poll_key_envelopes (
  poll_id                TEXT NOT NULL REFERENCES polls(id) ON DELETE CASCADE,
  recipient_id           TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  envelope               TEXT NOT NULL,
  recipient_identity_key TEXT NOT NULL,
  created_at             TEXT NOT NULL DEFAULT (datetime('now')),
  PRIMARY KEY (poll_id, recipient_id)
);
CREATE INDEX IF NOT EXISTS idx_poll_key_envelopes_recipient ON poll_key_envelopes(recipient_id);
CREATE INDEX IF NOT EXISTS idx_poll_key_envelopes_poll ON poll_key_envelopes(poll_id);

-- Calls E2EE: signalling + SFrame keys
CREATE TABLE IF NOT EXISTS call_e2ee_envelopes (
  call_id                TEXT NOT NULL REFERENCES calls(id) ON DELETE CASCADE,
  sender_id              TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  recipient_id           TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  kind                   TEXT NOT NULL CHECK (kind IN ('offer','answer','ice','sframe_key')),
  envelope               TEXT NOT NULL,
  recipient_identity_key TEXT NOT NULL,
  created_at             TEXT NOT NULL DEFAULT (datetime('now')),
  PRIMARY KEY (call_id, sender_id, recipient_id, kind)
);
CREATE INDEX IF NOT EXISTS idx_call_e2ee_envelopes_recipient ON call_e2ee_envelopes(recipient_id);
CREATE INDEX IF NOT EXISTS idx_call_e2ee_envelopes_call ON call_e2ee_envelopes(call_id);

CREATE TABLE IF NOT EXISTS group_call_e2ee_envelopes (
  group_call_id          TEXT NOT NULL REFERENCES group_calls(id) ON DELETE CASCADE,
  sender_id              TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  recipient_id           TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  kind                   TEXT NOT NULL CHECK (kind IN ('offer','answer','ice','sframe_key')),
  envelope               TEXT NOT NULL,
  recipient_identity_key TEXT NOT NULL,
  created_at             TEXT NOT NULL DEFAULT (datetime('now')),
  PRIMARY KEY (group_call_id, sender_id, recipient_id, kind)
);
CREATE INDEX IF NOT EXISTS idx_group_call_e2ee_envelopes_recipient ON group_call_e2ee_envelopes(recipient_id);
CREATE INDEX IF NOT EXISTS idx_group_call_e2ee_envelopes_call ON group_call_e2ee_envelopes(group_call_id);
