-- ============================================================
-- Fix RLS policies: current_setting('app.current_tenant_id', true)
-- returns '' (empty string), not NULL, once the session-local GUC
-- placeholder has been touched and then reset (e.g. after a COMMIT
-- or ROLLBACK of a transaction that used set_config(..., true)).
-- Casting '' to uuid raises "invalid input syntax for type uuid",
-- instead of the intended "no tenant context => no rows" behavior.
-- NULLIF(..., '') normalizes the empty string to NULL so the
-- comparison safely evaluates to NULL (no match) instead of erroring.
-- ============================================================

ALTER POLICY tenant_isolation ON personal_access_token
    USING (tenant_id = NULLIF(current_setting('app.current_tenant_id', true), '')::uuid)
    WITH CHECK (tenant_id = NULLIF(current_setting('app.current_tenant_id', true), '')::uuid);

ALTER POLICY tenant_isolation ON project
    USING (tenant_id = NULLIF(current_setting('app.current_tenant_id', true), '')::uuid)
    WITH CHECK (tenant_id = NULLIF(current_setting('app.current_tenant_id', true), '')::uuid);

ALTER POLICY tenant_isolation ON app_user
    USING (tenant_id = NULLIF(current_setting('app.current_tenant_id', true), '')::uuid)
    WITH CHECK (tenant_id = NULLIF(current_setting('app.current_tenant_id', true), '')::uuid);

ALTER POLICY tenant_isolation ON role_binding
    USING (tenant_id = NULLIF(current_setting('app.current_tenant_id', true), '')::uuid)
    WITH CHECK (tenant_id = NULLIF(current_setting('app.current_tenant_id', true), '')::uuid);

ALTER POLICY tenant_isolation ON tpr_item
    USING (tenant_id = NULLIF(current_setting('app.current_tenant_id', true), '')::uuid)
    WITH CHECK (tenant_id = NULLIF(current_setting('app.current_tenant_id', true), '')::uuid);

ALTER POLICY tenant_isolation ON tpr_item_version
    USING (tenant_id = NULLIF(current_setting('app.current_tenant_id', true), '')::uuid)
    WITH CHECK (tenant_id = NULLIF(current_setting('app.current_tenant_id', true), '')::uuid);

ALTER POLICY tenant_isolation ON subscription
    USING (tenant_id = NULLIF(current_setting('app.current_tenant_id', true), '')::uuid)
    WITH CHECK (tenant_id = NULLIF(current_setting('app.current_tenant_id', true), '')::uuid);

ALTER POLICY tenant_isolation ON tpr_usage
    USING (tenant_id = NULLIF(current_setting('app.current_tenant_id', true), '')::uuid)
    WITH CHECK (tenant_id = NULLIF(current_setting('app.current_tenant_id', true), '')::uuid);
