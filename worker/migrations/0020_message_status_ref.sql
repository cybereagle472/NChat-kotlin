-- A reply to somebody's status: the message carries the reference to that exact
-- update (`status_ref`) and its kind (`status_type`: text/image/video), so the
-- other side renders a quote card and can tap back into it. Only the id travels —
-- never the status's content or key.
ALTER TABLE messages ADD COLUMN status_ref TEXT;
ALTER TABLE messages ADD COLUMN status_type TEXT;
