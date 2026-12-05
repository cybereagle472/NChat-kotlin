-- Accounts that were deleted, kept as a marker so the people who were talking to them are told
-- the truth ("this account was deleted") instead of watching a name vanish mid-conversation.
--
-- The `users` row itself is kept, scrubbed of everything personal, because messages and friendships
-- point at it: erasing the row would take other people's history with it, which is not what
-- deleting *your* account should do to *their* chats.
CREATE TABLE IF NOT EXISTS deleted_accounts (
  user_id    TEXT PRIMARY KEY,
  deleted_at TEXT NOT NULL
);
