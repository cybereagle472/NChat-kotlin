-- Group calls beyond a mesh: each participant publishes one stream to the SFU and subscribes to
-- the others. A subscriber cannot ask for a stream without knowing the publisher's *session* id and
-- track names, so those are recorded here and read by the other participants.
--
-- The table is a directory, never media: session ids are opaque strings the SFU issued, track names
-- are "audio"/"video", and nothing about the content of a call is stored. Rows are deleted when the
-- call ends, and are keyed by (call_id, user_id) so a re-join replaces the previous session.
CREATE TABLE IF NOT EXISTS group_call_sfu (
  call_id    TEXT NOT NULL,
  user_id    TEXT NOT NULL,
  session_id TEXT NOT NULL,
  tracks     TEXT NOT NULL DEFAULT '',
  updated_at TEXT NOT NULL,
  PRIMARY KEY (call_id, user_id)
);

CREATE INDEX IF NOT EXISTS idx_gcsfu_call ON group_call_sfu(call_id);
