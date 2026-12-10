-- 0018: E2EE metadata columns for remaining surfaces (additive)
-- Production already applied this exact migration. Restored for fresh databases only.

ALTER TABLE users ADD COLUMN avatar_e2ee_envelope TEXT;
ALTER TABLE users ADD COLUMN avatar_e2ee_key_id TEXT;

ALTER TABLE statuses ADD COLUMN e2ee_payload TEXT;
ALTER TABLE statuses ADD COLUMN e2ee_key_id TEXT;

ALTER TABLE polls ADD COLUMN e2ee_enabled INTEGER NOT NULL DEFAULT 0;
ALTER TABLE polls ADD COLUMN e2ee_key_id TEXT;

ALTER TABLE poll_votes ADD COLUMN ciphertext TEXT;

ALTER TABLE calls ADD COLUMN e2ee_offer TEXT;
ALTER TABLE calls ADD COLUMN e2ee_answer TEXT;
ALTER TABLE calls ADD COLUMN sframe_key_id TEXT;

ALTER TABLE group_calls ADD COLUMN e2ee_enabled INTEGER NOT NULL DEFAULT 0;
ALTER TABLE group_calls ADD COLUMN sframe_key_id TEXT;
