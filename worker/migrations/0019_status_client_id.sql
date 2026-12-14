-- Idempotency key for status creation: a client retry after a timeout re-sends
-- the same client_id and gets the original row back instead of a duplicate.
ALTER TABLE statuses ADD COLUMN client_id TEXT;

CREATE UNIQUE INDEX statuses_user_client_idx
  ON statuses(user_id, client_id)
  WHERE client_id IS NOT NULL;
