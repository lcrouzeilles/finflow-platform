-- The movements listing reads one account's entries newest first and pages
-- with a (created_at, id) cursor. This index serves both the order and the
-- cursor's "older than" condition, so every page costs the same, however
-- deep. It replaces the plain account_id index, which it covers.
CREATE INDEX idx_journal_entries_account_created
    ON journal_entries (account_id, created_at DESC, id DESC)
    WHERE account_id IS NOT NULL;

DROP INDEX idx_journal_entries_account_id;
