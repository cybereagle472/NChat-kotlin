-- Track when a direct message reached the recipient's device (2 grey ticks)
-- before the recipient opens the chat and marks it read (2 blue/teal ticks).
ALTER TABLE messages ADD COLUMN delivered_at TEXT;
CREATE INDEX IF NOT EXISTS idx_messages_undelivered
  ON messages(receiver_id, sender_id, delivered_at)
  WHERE delivered_at IS NULL AND is_read = 0;
