-- One row per finished call: what the media did, never what was said.
--
-- Written when a call ends, from the client's own WebRTC statistics. It exists so a poor call can
-- be recognised afterwards — which network, which device, direct or relayed — instead of being
-- guessed at. No addresses, no contacts, no content: the columns are counters and labels.
CREATE TABLE IF NOT EXISTS call_quality (
  id TEXT PRIMARY KEY,
  user_id TEXT NOT NULL,
  call_id TEXT,
  call_type TEXT NOT NULL,
  duration_seconds INTEGER NOT NULL DEFAULT 0,
  codec TEXT,
  relay INTEGER NOT NULL DEFAULT 0,
  out_kbps INTEGER NOT NULL DEFAULT 0,
  in_kbps INTEGER NOT NULL DEFAULT 0,
  loss_percent REAL NOT NULL DEFAULT 0,
  rtt_ms INTEGER NOT NULL DEFAULT 0,
  width INTEGER NOT NULL DEFAULT 0,
  height INTEGER NOT NULL DEFAULT 0,
  fps INTEGER NOT NULL DEFAULT 0,
  network TEXT,
  device TEXT,
  sdk_int INTEGER NOT NULL DEFAULT 0,
  created_at TEXT NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_call_quality_created ON call_quality(created_at);
CREATE INDEX IF NOT EXISTS idx_call_quality_user ON call_quality(user_id, created_at);
