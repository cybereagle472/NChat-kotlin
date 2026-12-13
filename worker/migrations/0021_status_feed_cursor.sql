-- Phase C: the status feed pages by (created_at, id) with a cursor; the pair
-- needs an index so each page stays a range scan as statuses accumulate.
-- Idempotent: safe to run twice.
CREATE INDEX IF NOT EXISTS idx_statuses_created_id ON statuses(created_at, id);
