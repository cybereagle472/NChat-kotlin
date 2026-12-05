-- Per-status selected users for WhatsApp-style custom audiences.
-- privacy='contacts_except' excludes these users; 'only_share_with' includes only them.
CREATE TABLE status_audience (
  status_id TEXT NOT NULL REFERENCES statuses(id) ON DELETE CASCADE,
  user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  PRIMARY KEY (status_id, user_id)
);
CREATE INDEX idx_status_audience_user ON status_audience(user_id, status_id);
