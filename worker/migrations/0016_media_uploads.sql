-- Chunked (resumable) media uploads: one row per in-flight upload session.
-- Parts live in R2 under uploads/<session id>/<part number> until the client
-- completes the upload, at which point they are assembled into the final
-- object and this row is deleted. Sessions abandoned for over 24 hours are
-- swept by the cron (lib/chunked-media). Sealed columns mirror media_attachments
-- so an assembled sealed file lands with exactly the single-shot semantics.
CREATE TABLE IF NOT EXISTS media_uploads (
  id TEXT PRIMARY KEY,
  user_id TEXT NOT NULL REFERENCES users(id),
  object_key TEXT NOT NULL,
  file_name TEXT NOT NULL,
  mime_type TEXT NOT NULL,
  file_size INTEGER NOT NULL,
  purpose TEXT,
  sealed_for_user TEXT,
  sealed_for_group TEXT,
  chunk_size INTEGER NOT NULL,
  created_at TEXT NOT NULL DEFAULT (datetime('now')),
  updated_at TEXT NOT NULL DEFAULT (datetime('now'))
);
CREATE INDEX IF NOT EXISTS idx_media_uploads_user ON media_uploads(user_id, updated_at);
