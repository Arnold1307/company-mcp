-- ============================================================
-- V5: Provision the non-superuser application role `tpr_app`.
--
-- Stage 1 shipped with the application connecting to PostgreSQL as
-- the bootstrap superuser (`tpr`). Superusers bypass ALL Row-Level
-- Security policies -- even FORCE ROW LEVEL SECURITY -- silently
-- defeating the tenant-isolation guarantees the schema enforces.
--
-- This migration provisions a dedicated LOGIN role that is NOT a
-- superuser and holds only DML privileges (SELECT/INSERT/UPDATE/
-- DELETE). The application (JPA/Hikari) connects as this role, so it
-- is subject to the same RLS policies as every tenant. Flyway keeps
-- running migrations as the superuser owner.
--
-- Idempotent: safe to run when `tpr_app` already exists (e.g. the
-- integration-test harness pre-creates the role before Flyway runs).
-- ============================================================

-- 1) Create the login role if it does not already exist.
DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'tpr_app') THEN
        CREATE ROLE tpr_app LOGIN PASSWORD 'tpr_app';
    END IF;
END $$;

-- 2) Connect + schema usage.
GRANT CONNECT ON DATABASE tpr TO tpr_app;
GRANT USAGE ON SCHEMA public TO tpr_app;

-- 3) DML-only grants on all existing tables and sequences (no DDL,
--    no ownership, no superuser).
GRANT SELECT, INSERT, UPDATE, DELETE ON ALL TABLES IN SCHEMA public TO tpr_app;
GRANT USAGE, SELECT ON ALL SEQUENCES IN SCHEMA public TO tpr_app;

-- 4) Default privileges so future objects created by the migration
--    owner are usable by the application role without another grant.
ALTER DEFAULT PRIVILEGES IN SCHEMA public
    GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO tpr_app;
ALTER DEFAULT PRIVILEGES IN SCHEMA public
    GRANT USAGE, SELECT ON SEQUENCES TO tpr_app;

-- 5) personal_access_token is ENABLE-only (no FORCE) RLS: the initial
--    PAT lookup happens before a tenant context can be set. Only the
--    table *owner* is exempt from ENABLE-only RLS, so hand ownership of
--    this single table to tpr_app. This mirrors V4 (a no-op on a fresh
--    database where tpr_app did not yet exist) and is now re-applied
--    here, where the role is guaranteed to exist. Every other table
--    keeps its superuser owner and full FORCE RLS enforcement.
ALTER TABLE personal_access_token OWNER TO tpr_app;
