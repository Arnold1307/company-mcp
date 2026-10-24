-- ============================================================
-- V10: Enforce "at most one PUBLISHED version per item and channel"
-- in the database.
--
-- VersionService.publish() auto-deprecates the previous PUBLISHED version,
-- but that check runs in the application. Two concurrent publish calls could
-- both see no PUBLISHED version and both promote theirs. A partial unique index
-- makes the second insert/update fail instead.
--
-- Seed data (V2) has exactly one PUBLISHED STABLE version per item, so this
-- index can be created on existing data.
-- ============================================================

CREATE UNIQUE INDEX uq_tpr_item_version_one_published
    ON tpr_item_version (item_id, channel)
    WHERE lifecycle = 'PUBLISHED';
