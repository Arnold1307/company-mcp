-- ============================================================
-- V6: OIDC user provisioning support (Stage 2, Task 3).
--
-- Adds two columns to app_user:
--   * app_role  — the provisioning RBAC role assigned to a user, mirrored
--                 into a TENANT-scoped role_binding by RoleProvisioner.
--                 Domain restricted to the AppRole enum values via a CHECK
--                 constraint (matches the codebase convention of storing
--                 enums as VARCHAR + @Enumerated(STRING), e.g. role_binding.role).
--   * oauth2_id — the Entra ID immutable object id (`oid` claim) used to
--                 link an external OIDC identity to an internal AppUser.
--
-- Existing Stage 1 seed users are backfilled with sensible provisioning
-- roles. Uniqueness of email and oauth2_id is enforced per tenant.
--
-- Flyway runs these statements as the schema-owner superuser (`tpr`), which
-- bypasses Row-Level Security, so no tenant context is required here.
-- ============================================================

ALTER TABLE app_user
    ADD COLUMN app_role  VARCHAR(20)  NOT NULL DEFAULT 'VIEWER',
    ADD COLUMN oauth2_id VARCHAR(255);

ALTER TABLE app_user
    ADD CONSTRAINT app_user_app_role_check
        CHECK (app_role IN ('ADMIN', 'EDITOR', 'VIEWER', 'NONE'));

-- Backfill provisioning roles for the Stage 1 seed users.
UPDATE app_user SET app_role = 'ADMIN'  WHERE id = 'c3c3c3c3-0000-4000-8000-000000000001'; -- alice
UPDATE app_user SET app_role = 'EDITOR' WHERE id = 'c3c3c3c3-0000-4000-8000-000000000002'; -- bob
UPDATE app_user SET app_role = 'VIEWER' WHERE id = 'c3c3c3c3-0000-4000-8000-000000000003'; -- carol

-- Email must be unique within a tenant.
ALTER TABLE app_user
    ADD CONSTRAINT uq_app_user_tenant_email UNIQUE (tenant_id, email);

-- OIDC subject (Entra `oid`) must be unique within a tenant when present.
-- NULLs are considered distinct by Postgres, so password-authenticated seed
-- users (oauth2_id IS NULL) are unaffected.
ALTER TABLE app_user
    ADD CONSTRAINT uq_app_user_tenant_oauth2 UNIQUE (tenant_id, oauth2_id);
