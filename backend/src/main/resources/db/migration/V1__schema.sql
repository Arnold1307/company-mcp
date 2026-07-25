CREATE EXTENSION IF NOT EXISTS pgcrypto;

-- ============================================================
-- Identity tables
-- ============================================================

CREATE TABLE tenant (
    id         UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    slug       VARCHAR(63) NOT NULL UNIQUE,
    name       VARCHAR(255) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE project (
    id         UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id  UUID NOT NULL REFERENCES tenant(id),
    slug       VARCHAR(63) NOT NULL,
    name       VARCHAR(255) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (tenant_id, slug)
);

CREATE TABLE app_user (
    id            UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id     UUID NOT NULL REFERENCES tenant(id),
    username      VARCHAR(63) NOT NULL,
    email         VARCHAR(255) NOT NULL,
    password_hash VARCHAR(255) NOT NULL,
    created_at    TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (tenant_id, username)
);

-- ============================================================
-- Authorization
-- ============================================================

CREATE TABLE role_binding (
    id         UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id  UUID NOT NULL REFERENCES tenant(id),
    user_id    UUID NOT NULL REFERENCES app_user(id),
    scope_type VARCHAR(20) NOT NULL,
    scope_id   UUID NOT NULL,
    role       VARCHAR(20) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (user_id, scope_type, scope_id)
);

CREATE TABLE personal_access_token (
    id           UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id    UUID NOT NULL REFERENCES tenant(id),
    user_id      UUID NOT NULL REFERENCES app_user(id),
    name         VARCHAR(255) NOT NULL,
    token_hash   VARCHAR(64) NOT NULL UNIQUE,
    token_prefix VARCHAR(12) NOT NULL,
    expires_at   TIMESTAMPTZ,
    last_used_at TIMESTAMPTZ,
    created_at   TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- ============================================================
-- Catalog
-- ============================================================

CREATE TABLE tpr_item (
    id          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id   UUID NOT NULL REFERENCES tenant(id),
    name        VARCHAR(127) NOT NULL,
    display_name VARCHAR(255) NOT NULL,
    description TEXT,
    type        VARCHAR(20) NOT NULL,
    scope_type  VARCHAR(20) NOT NULL,
    scope_id    UUID NOT NULL,
    enforcement VARCHAR(20) NOT NULL,
    created_by  UUID NOT NULL REFERENCES app_user(id),
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (tenant_id, name, scope_type, scope_id)
);

CREATE TABLE tpr_item_version (
    id             UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id      UUID NOT NULL REFERENCES tenant(id),
    item_id        UUID NOT NULL REFERENCES tpr_item(id) ON DELETE CASCADE,
    version_number VARCHAR(20) NOT NULL,
    channel        VARCHAR(10) NOT NULL,
    lifecycle      VARCHAR(20) NOT NULL,
    content_type   VARCHAR(30) NOT NULL,
    content        TEXT NOT NULL,
    created_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (item_id, version_number)
);

CREATE TABLE subscription (
    id             UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id      UUID NOT NULL REFERENCES tenant(id),
    user_id        UUID NOT NULL REFERENCES app_user(id),
    item_id        UUID NOT NULL REFERENCES tpr_item(id) ON DELETE CASCADE,
    opted_in       BOOLEAN NOT NULL,
    pinned_version UUID REFERENCES tpr_item_version(id),
    created_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (user_id, item_id)
);

-- ============================================================
-- Telemetry
-- ============================================================

CREATE TABLE tpr_usage (
    id         UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id  UUID NOT NULL REFERENCES tenant(id),
    user_id    UUID NOT NULL REFERENCES app_user(id),
    item_id    UUID NOT NULL REFERENCES tpr_item(id),
    version_id UUID NOT NULL REFERENCES tpr_item_version(id),
    project_id UUID REFERENCES project(id),
    action     VARCHAR(20) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX idx_tpr_usage_user_action ON tpr_usage (user_id, action, created_at);

-- ============================================================
-- Row Level Security
-- ============================================================

-- personal_access_token: ENABLE only (no FORCE) — auth must query before tenant context is set
ALTER TABLE personal_access_token ENABLE ROW LEVEL SECURITY;
CREATE POLICY tenant_isolation ON personal_access_token
    FOR ALL
    USING (tenant_id = current_setting('app.current_tenant_id', true)::uuid)
    WITH CHECK (tenant_id = current_setting('app.current_tenant_id', true)::uuid);

-- All other tables: ENABLE + FORCE
ALTER TABLE project ENABLE ROW LEVEL SECURITY;
ALTER TABLE project FORCE ROW LEVEL SECURITY;
CREATE POLICY tenant_isolation ON project
    FOR ALL
    USING (tenant_id = current_setting('app.current_tenant_id', true)::uuid)
    WITH CHECK (tenant_id = current_setting('app.current_tenant_id', true)::uuid);

ALTER TABLE app_user ENABLE ROW LEVEL SECURITY;
ALTER TABLE app_user FORCE ROW LEVEL SECURITY;
CREATE POLICY tenant_isolation ON app_user
    FOR ALL
    USING (tenant_id = current_setting('app.current_tenant_id', true)::uuid)
    WITH CHECK (tenant_id = current_setting('app.current_tenant_id', true)::uuid);

ALTER TABLE role_binding ENABLE ROW LEVEL SECURITY;
ALTER TABLE role_binding FORCE ROW LEVEL SECURITY;
CREATE POLICY tenant_isolation ON role_binding
    FOR ALL
    USING (tenant_id = current_setting('app.current_tenant_id', true)::uuid)
    WITH CHECK (tenant_id = current_setting('app.current_tenant_id', true)::uuid);

ALTER TABLE tpr_item ENABLE ROW LEVEL SECURITY;
ALTER TABLE tpr_item FORCE ROW LEVEL SECURITY;
CREATE POLICY tenant_isolation ON tpr_item
    FOR ALL
    USING (tenant_id = current_setting('app.current_tenant_id', true)::uuid)
    WITH CHECK (tenant_id = current_setting('app.current_tenant_id', true)::uuid);

ALTER TABLE tpr_item_version ENABLE ROW LEVEL SECURITY;
ALTER TABLE tpr_item_version FORCE ROW LEVEL SECURITY;
CREATE POLICY tenant_isolation ON tpr_item_version
    FOR ALL
    USING (tenant_id = current_setting('app.current_tenant_id', true)::uuid)
    WITH CHECK (tenant_id = current_setting('app.current_tenant_id', true)::uuid);

ALTER TABLE subscription ENABLE ROW LEVEL SECURITY;
ALTER TABLE subscription FORCE ROW LEVEL SECURITY;
CREATE POLICY tenant_isolation ON subscription
    FOR ALL
    USING (tenant_id = current_setting('app.current_tenant_id', true)::uuid)
    WITH CHECK (tenant_id = current_setting('app.current_tenant_id', true)::uuid);

ALTER TABLE tpr_usage ENABLE ROW LEVEL SECURITY;
ALTER TABLE tpr_usage FORCE ROW LEVEL SECURITY;
CREATE POLICY tenant_isolation ON tpr_usage
    FOR ALL
    USING (tenant_id = current_setting('app.current_tenant_id', true)::uuid)
    WITH CHECK (tenant_id = current_setting('app.current_tenant_id', true)::uuid);
