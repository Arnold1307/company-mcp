-- Remove enforcement column; items are henceforth unconditionally included in the effective set.
ALTER TABLE tpr_item DROP COLUMN enforcement;
