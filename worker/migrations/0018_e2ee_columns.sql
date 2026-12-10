-- 0018: E2EE metadata columns for remaining surfaces (additive)
-- Each ALTER is idempotent if run once; on re-run D1 will error "duplicate column"
-- which is safe to ignore (the column already exists). Test runner runs once.

-- Users: avatar E2EE (encrypted profile pic)
ALTER TABLE users ADD COLUMN avatar_e2ee_envelope TEXT;
ALTER TABLE users ADD COLUMN avatar_e2ee_key_id TEXT;

-- Statuses: per-status E2EE payload (encrypted caption + media pointers)
ALTER TABLE statuses ADD COLUMN e2ee_payload TEXT;
ALTER TABLE statuses ADD COLUMN e2ee_key_id TEXT;

-- Polls: per-poll E2EE flag and key id
ALTER TABLE polls ADD COLUMN e2ee_enabled INTEGER NOT NULL DEFAULT 0;
ALTER TABLE polls ADD COLUMN e2ee_key_id TEXT;

-- Poll votes: ciphertext for private votes
ALTER TABLE poll_votes ADD COLUMN ciphertext TEXT;

-- Calls: E2EE signalling (ciphertext of offer/answer) + SFrame key id
ALTER TABLE calls ADD COLUMN e2ee_offer TEXT;
ALTER TABLE calls ADD COLUMN e2ee_answer TEXT;
ALTER TABLE calls ADD COLUMN sframe_key_id TEXT;

-- Group calls: E2EE flag + SFrame key id
ALTER TABLE group_calls ADD COLUMN e2ee_enabled INTEGER NOT NULL DEFAULT 0;
ALTER TABLE group_calls ADD COLUMN sframe_key_id TEXT;
