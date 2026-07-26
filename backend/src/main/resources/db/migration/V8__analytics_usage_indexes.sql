-- ============================================================
-- V8: Indexes supporting the dashboard analytics aggregates (Stage 2, Task 11).
--
-- V1 only created idx_tpr_usage_user_action (user_id, action, created_at),
-- which does not help the two dominant dashboard query shapes:
--
--   * top-items / daily-activity — scan tpr_usage by tenant over a
--     created_at range, so (tenant_id, created_at) is the driving index.
--     The RLS policy adds the tenant_id predicate implicitly, so the
--     planner can use the composite index for both legs.
--   * top-items — joins tpr_item on item_id and groups by it.
--
-- IF NOT EXISTS keeps the migration safe on databases where an operator
-- already added equivalent indexes by hand.
-- ============================================================

CREATE INDEX IF NOT EXISTS idx_usage_tenant_recorded ON tpr_usage (tenant_id, created_at);
CREATE INDEX IF NOT EXISTS idx_usage_item ON tpr_usage (item_id);
