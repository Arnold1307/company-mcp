-- ============================================================
-- V11: Optimistic locking for TprItem (@Version)
--
-- Prevents lost updates when concurrent modifications occur on
-- the same catalog item.
-- ============================================================

ALTER TABLE tpr_item
    ADD COLUMN opt_lock_version BIGINT NOT NULL DEFAULT 0;
