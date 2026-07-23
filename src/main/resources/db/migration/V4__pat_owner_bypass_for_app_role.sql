-- ============================================================
-- personal_access_token is ENABLE-only (no FORCE) so that PAT
-- lookup can happen before the tenant is known and RLS context
-- can be set. Postgres, however, only exempts the *table owner*
-- (or a superuser) from ENABLE-only RLS -- a role that merely has
-- SELECT/INSERT/UPDATE/DELETE grants (such as the tpr_app
-- integration-test role, or any future non-superuser application
-- role) is still subject to the tenant_isolation policy and would
-- see zero rows without a tenant context set, breaking PAT auth.
--
-- Reassigning ownership of this one table to the application role
-- gives it the intended owner-bypass, while every other table
-- keeps its original owner and therefore its full (FORCE) RLS
-- enforcement is untouched.
--
-- This is a no-op when no such role exists (e.g. local/dev setups
-- where the application connects as the same superuser that ran
-- the migrations, per application.yml -- RLS is bypassed there
-- anyway since that user is a superuser).
-- ============================================================

DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'tpr_app') THEN
        ALTER TABLE personal_access_token OWNER TO tpr_app;
    END IF;
END $$;
