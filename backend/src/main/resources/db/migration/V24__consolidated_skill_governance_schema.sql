-- ============================================================
-- V24: Consolidated Skill Governance, Personal Skills, Discover,
--      Eval Lab, Rule Proposals & AI Routing Schema (Tenant + FORCE RLS)
-- ============================================================

-- ------------------------------------------------------------
-- 1. Extend app_user with profile & account lifecycle fields
-- ------------------------------------------------------------
ALTER TABLE app_user
    ADD COLUMN IF NOT EXISTS display_name  VARCHAR(255),
    ADD COLUMN IF NOT EXISTS active        BOOLEAN NOT NULL DEFAULT true,
    ADD COLUMN IF NOT EXISTS avatar_color  VARCHAR(32) NOT NULL DEFAULT '#6c5ce7',
    ADD COLUMN IF NOT EXISTS job_title     VARCHAR(255),
    ADD COLUMN IF NOT EXISTS token_version INTEGER NOT NULL DEFAULT 0;

CREATE INDEX IF NOT EXISTS idx_app_user_active ON app_user (tenant_id, active);

UPDATE app_user SET display_name = 'Alice (Admin)', job_title = 'Platform Admin', avatar_color = '#6c5ce7'
WHERE id = 'c3c3c3c3-0000-4000-8000-000000000001' AND display_name IS NULL;
UPDATE app_user SET display_name = 'Bob (Editor)', job_title = 'Senior Engineer', avatar_color = '#0984e3'
WHERE id = 'c3c3c3c3-0000-4000-8000-000000000002' AND display_name IS NULL;
UPDATE app_user SET display_name = 'Carol (Viewer)', job_title = 'Software Developer', avatar_color = '#00b894'
WHERE id = 'c3c3c3c3-0000-4000-8000-000000000003' AND display_name IS NULL;

-- ------------------------------------------------------------
-- 2. Teams, Team Memberships & Governance Scopes
-- ------------------------------------------------------------
CREATE TABLE team (
    id          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id   UUID NOT NULL REFERENCES tenant(id),
    name        VARCHAR(255) NOT NULL,
    description TEXT,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (tenant_id, name)
);

CREATE TABLE team_membership (
    tenant_id UUID NOT NULL REFERENCES tenant(id),
    team_id   UUID NOT NULL REFERENCES team(id) ON DELETE CASCADE,
    user_id   UUID NOT NULL REFERENCES app_user(id) ON DELETE CASCADE,
    PRIMARY KEY (team_id, user_id)
);

CREATE TABLE skill_scope (
    id            UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id     UUID NOT NULL REFERENCES tenant(id),
    level         VARCHAR(20) NOT NULL CHECK (level IN ('COMPANY', 'PROJECT', 'PERSONAL')),
    key           VARCHAR(63) NOT NULL,
    name          VARCHAR(255) NOT NULL,
    mcp_path      VARCHAR(255) NOT NULL,
    project_id    UUID REFERENCES project(id) ON DELETE SET NULL,
    owner_user_id UUID REFERENCES app_user(id) ON DELETE SET NULL,
    version       BIGINT NOT NULL DEFAULT 0,
    UNIQUE (tenant_id, key),
    UNIQUE (tenant_id, mcp_path)
);

CREATE UNIQUE INDEX uq_skill_scope_company_per_tenant
    ON skill_scope (tenant_id, level) WHERE level = 'COMPANY';

CREATE TABLE skill_scope_membership (
    tenant_id UUID NOT NULL REFERENCES tenant(id),
    scope_id  UUID NOT NULL REFERENCES skill_scope(id) ON DELETE CASCADE,
    user_id   UUID NOT NULL REFERENCES app_user(id) ON DELETE CASCADE,
    role      VARCHAR(32) NOT NULL CHECK (role IN ('MEMBER', 'MAINTAINER')),
    PRIMARY KEY (scope_id, user_id)
);

-- ------------------------------------------------------------
-- 3. Categories (unified for Team ownership & Catalog Chips)
-- ------------------------------------------------------------
CREATE TABLE skill_category (
    id            UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id     UUID NOT NULL REFERENCES tenant(id),
    key           VARCHAR(100) NOT NULL,
    label         VARCHAR(255) NOT NULL,
    owner_team_id UUID REFERENCES team(id) ON DELETE SET NULL,
    sort_order    INT NOT NULL DEFAULT 0,
    chip          BOOLEAN NOT NULL DEFAULT true,
    created_at    TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (tenant_id, key)
);

-- ------------------------------------------------------------
-- 4. Governed Skill Catalog, Versions, Files & Social
-- ------------------------------------------------------------
CREATE TABLE skill (
    id                   UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id            UUID NOT NULL REFERENCES tenant(id),
    name                 VARCHAR(127) NOT NULL,
    scope_id             UUID NOT NULL REFERENCES skill_scope(id),
    category_id          UUID NOT NULL REFERENCES skill_category(id),
    owner_team_id        UUID REFERENCES team(id) ON DELETE SET NULL,
    created_by           UUID REFERENCES app_user(id) ON DELETE SET NULL,
    tpr_item_id          UUID REFERENCES tpr_item(id) ON DELETE SET NULL,
    status               VARCHAR(32) NOT NULL DEFAULT 'ACTIVE'
                             CHECK (status IN ('DRAFT', 'IN_REVIEW', 'ACTIVE', 'DEPRECATED', 'ARCHIVED', 'PUBLISHED')),
    replaced_by_skill_id UUID REFERENCES skill(id) ON DELETE SET NULL,
    locked               BOOLEAN NOT NULL DEFAULT false,
    verified             BOOLEAN NOT NULL DEFAULT false,
    quality_score        INT NOT NULL DEFAULT 100 CHECK (quality_score BETWEEN 0 AND 100),
    rating_avg           NUMERIC(3,2) NOT NULL DEFAULT 0,
    rating_count         INT NOT NULL DEFAULT 0,
    current_version_id   UUID,
    roles                TEXT[] NOT NULL DEFAULT '{}',
    created_at           TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at           TIMESTAMPTZ NOT NULL DEFAULT now(),
    version              BIGINT NOT NULL DEFAULT 0,
    UNIQUE (tenant_id, scope_id, name)
);

CREATE INDEX idx_skill_tenant_scope ON skill (tenant_id, scope_id);
CREATE INDEX idx_skill_tenant_name ON skill (tenant_id, name);

CREATE TABLE skill_version (
    id                UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id         UUID NOT NULL REFERENCES tenant(id),
    skill_id          UUID NOT NULL REFERENCES skill(id) ON DELETE CASCADE,
    version           VARCHAR(64) NOT NULL,
    version_number    INT NOT NULL DEFAULT 1,
    channel           VARCHAR(16) NOT NULL DEFAULT 'STABLE' CHECK (channel IN ('STABLE', 'BETA')),
    state             VARCHAR(20) NOT NULL DEFAULT 'PUBLISHED' CHECK (state IN ('DRAFT', 'PUBLISHED', 'REVOKED')),
    title             VARCHAR(255) NOT NULL,
    description       TEXT NOT NULL DEFAULT '',
    content_markdown  TEXT NOT NULL DEFAULT '',
    frontmatter       JSONB NOT NULL DEFAULT '{}'::jsonb,
    changelog         TEXT,
    content_sha256    VARCHAR(64) NOT NULL DEFAULT '',
    bundle_ref        TEXT,
    platforms         TEXT[] NOT NULL DEFAULT '{}',
    security_score    INT NOT NULL DEFAULT 100,
    security_findings TEXT,
    submission_id     UUID,
    tpr_version_id    UUID REFERENCES tpr_item_version(id) ON DELETE SET NULL,
    published_by      UUID REFERENCES app_user(id) ON DELETE SET NULL,
    published_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    search_fts        tsvector GENERATED ALWAYS AS (
                          to_tsvector('german',
                              coalesce(title, '') || ' ' ||
                              coalesce(description, '') || ' ' ||
                              coalesce(content_markdown, ''))
                      ) STORED,
    UNIQUE (skill_id, version)
);

CREATE INDEX idx_skill_version_skill ON skill_version (skill_id);
CREATE INDEX idx_skill_version_fts ON skill_version USING gin (search_fts);

ALTER TABLE skill
    ADD CONSTRAINT fk_skill_current_version
        FOREIGN KEY (current_version_id) REFERENCES skill_version(id) ON DELETE SET NULL;

CREATE TABLE skill_file (
    id          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id   UUID NOT NULL REFERENCES tenant(id),
    version_id  UUID NOT NULL REFERENCES skill_version(id) ON DELETE CASCADE,
    path        TEXT NOT NULL,
    media_type  VARCHAR(120) NOT NULL DEFAULT 'text/markdown',
    description VARCHAR(500),
    size_bytes  BIGINT NOT NULL DEFAULT 0,
    content     TEXT NOT NULL,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (version_id, path)
);

CREATE TABLE skill_embedding (
    tenant_id      UUID NOT NULL REFERENCES tenant(id),
    version_id     UUID NOT NULL REFERENCES skill_version(id) ON DELETE CASCADE,
    model_key      VARCHAR(255) NOT NULL,
    dimensions     INT NOT NULL,
    embedding_json JSONB,
    created_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (version_id, model_key)
);

DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_extension WHERE extname = 'vector') THEN
        ALTER TABLE skill_embedding ADD COLUMN IF NOT EXISTS embedding vector;
    END IF;
END $$;

CREATE TABLE skill_comment (
    id         UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id  UUID NOT NULL REFERENCES tenant(id),
    skill_id   UUID NOT NULL REFERENCES skill(id) ON DELETE CASCADE,
    user_id    UUID NOT NULL REFERENCES app_user(id) ON DELETE CASCADE,
    content    TEXT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE skill_like (
    tenant_id  UUID NOT NULL REFERENCES tenant(id),
    user_id    UUID NOT NULL REFERENCES app_user(id) ON DELETE CASCADE,
    skill_id   UUID NOT NULL REFERENCES skill(id) ON DELETE CASCADE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (user_id, skill_id)
);

CREATE TABLE skill_watch (
    tenant_id  UUID NOT NULL REFERENCES tenant(id),
    user_id    UUID NOT NULL REFERENCES app_user(id) ON DELETE CASCADE,
    skill_id   UUID NOT NULL REFERENCES skill(id) ON DELETE CASCADE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (user_id, skill_id)
);

-- ------------------------------------------------------------
-- 5. Personal Skills & Version History
-- ------------------------------------------------------------
CREATE TABLE personal_skill (
    id                      UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id               UUID NOT NULL REFERENCES tenant(id),
    user_id                 UUID NOT NULL REFERENCES app_user(id) ON DELETE CASCADE,
    name                    VARCHAR(255) NOT NULL,
    description             VARCHAR(1000),
    trigger_context         VARCHAR(500),
    content_markdown        TEXT NOT NULL,
    active_version_number   INT,
    published_category_name VARCHAR(255),
    published_category_id   UUID REFERENCES skill_category(id) ON DELETE SET NULL,
    published_skill_slug    VARCHAR(255),
    created_at              TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at              TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX idx_personal_skill_user ON personal_skill (tenant_id, user_id);

CREATE TABLE personal_skill_version (
    id                UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id         UUID NOT NULL REFERENCES tenant(id),
    personal_skill_id UUID NOT NULL REFERENCES personal_skill(id) ON DELETE CASCADE,
    version_number    INT NOT NULL,
    name              VARCHAR(255) NOT NULL,
    description       VARCHAR(1000),
    trigger_context   VARCHAR(500),
    content_markdown  TEXT NOT NULL,
    created_at        TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (personal_skill_id, version_number)
);

-- ------------------------------------------------------------
-- 6. Discover Repositories & Favorites
-- ------------------------------------------------------------
CREATE TABLE discover_repo (
    id            UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id     UUID NOT NULL REFERENCES tenant(id),
    full_name     VARCHAR(255) NOT NULL,
    display_name  VARCHAR(255) NOT NULL,
    description   VARCHAR(500),
    curated_order INT,
    added_by      UUID REFERENCES app_user(id) ON DELETE SET NULL,
    created_at    TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (tenant_id, full_name)
);

CREATE TABLE user_favorite_repo (
    tenant_id UUID NOT NULL REFERENCES tenant(id),
    user_id   UUID NOT NULL REFERENCES app_user(id) ON DELETE CASCADE,
    repo_id   UUID NOT NULL REFERENCES discover_repo(id) ON DELETE CASCADE,
    PRIMARY KEY (user_id, repo_id)
);

CREATE TABLE user_favorite_skill (
    id         UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id  UUID NOT NULL REFERENCES tenant(id),
    user_id    UUID NOT NULL REFERENCES app_user(id) ON DELETE CASCADE,
    repo_id    UUID NOT NULL REFERENCES discover_repo(id) ON DELETE CASCADE,
    skill_path VARCHAR(500) NOT NULL,
    title      VARCHAR(255) NOT NULL,
    saved_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (user_id, repo_id, skill_path)
);

-- ------------------------------------------------------------
-- 7. Eval Lab
-- ------------------------------------------------------------
CREATE TABLE eval_run (
    id            UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id     UUID NOT NULL REFERENCES tenant(id),
    user_id       UUID NOT NULL REFERENCES app_user(id) ON DELETE CASCADE,
    created_at    TIMESTAMPTZ NOT NULL DEFAULT now(),
    response_json TEXT NOT NULL
);

CREATE INDEX idx_eval_run_user_created ON eval_run (tenant_id, user_id, created_at DESC);

-- ------------------------------------------------------------
-- 8. Rule Proposals Inbox
-- ------------------------------------------------------------
CREATE TABLE rule_proposal (
    id                 UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id          UUID NOT NULL REFERENCES tenant(id),
    source_system      VARCHAR(100) NOT NULL,
    source_id          VARCHAR(255) NOT NULL,
    payload_hash       VARCHAR(64) NOT NULL,
    target_team_id     UUID NOT NULL REFERENCES team(id) ON DELETE CASCADE,
    target_category_id UUID REFERENCES skill_category(id) ON DELETE SET NULL,
    title              VARCHAR(255) NOT NULL,
    description        TEXT,
    content_markdown   TEXT NOT NULL,
    suggested_slug     VARCHAR(255),
    state              VARCHAR(32) NOT NULL DEFAULT 'OPEN',
    dismissed_reason   VARCHAR(2000),
    accepted_skill_id  UUID REFERENCES skill(id) ON DELETE SET NULL,
    version            BIGINT NOT NULL DEFAULT 0,
    created_at         TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at         TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (tenant_id, source_system, source_id)
);

CREATE INDEX idx_rule_proposal_team_state ON rule_proposal (tenant_id, target_team_id, state);

-- ------------------------------------------------------------
-- 9. Submissions, Approvals, Quality Checks, Bundles & Releases
-- ------------------------------------------------------------
CREATE TABLE bundle_blob (
    ref        TEXT PRIMARY KEY,
    tenant_id  UUID NOT NULL REFERENCES tenant(id),
    sha256     VARCHAR(64) NOT NULL,
    size_bytes BIGINT NOT NULL,
    data       BYTEA NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE SEQUENCE IF NOT EXISTS submission_seq START WITH 1001;

CREATE TABLE submission (
    id               UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id        UUID NOT NULL REFERENCES tenant(id),
    key              VARCHAR(64) NOT NULL DEFAULT ('SUB-' || nextval('submission_seq')),
    kind             VARCHAR(32) NOT NULL CHECK (kind IN ('NEW', 'UPDATE', 'PROMOTE', 'DEPRECATE')),
    skill_name       VARCHAR(127) NOT NULL,
    target_scope_id  UUID NOT NULL REFERENCES skill_scope(id),
    category_id      UUID REFERENCES skill_category(id) ON DELETE SET NULL,
    base_version_id  UUID REFERENCES skill_version(id) ON DELETE SET NULL,
    proposed_version VARCHAR(64) NOT NULL,
    state            VARCHAR(32) NOT NULL DEFAULT 'DRAFT',
    author_id        UUID NOT NULL REFERENCES app_user(id),
    mr_project_path  TEXT,
    mr_branch        TEXT,
    mr_iid           INT,
    mr_web_url       TEXT,
    mr_state         VARCHAR(32),
    mr_checked_at    TIMESTAMPTZ,
    pipeline_status  TEXT,
    created_at       TIMESTAMPTZ NOT NULL DEFAULT now(),
    submitted_at     TIMESTAMPTZ,
    decided_at       TIMESTAMPTZ,
    version          BIGINT NOT NULL DEFAULT 0,
    UNIQUE (tenant_id, key)
);

CREATE INDEX idx_submission_author ON submission (tenant_id, author_id);
CREATE INDEX idx_submission_state ON submission (tenant_id, state);
CREATE INDEX idx_submission_mr_state ON submission (mr_state);

CREATE TABLE submission_file (
    tenant_id     UUID NOT NULL REFERENCES tenant(id),
    submission_id UUID NOT NULL REFERENCES submission(id) ON DELETE CASCADE,
    path          TEXT NOT NULL,
    content       TEXT NOT NULL,
    media_type    VARCHAR(120) NOT NULL DEFAULT 'text/markdown',
    size_bytes    BIGINT NOT NULL DEFAULT 0,
    PRIMARY KEY (submission_id, path)
);

CREATE TABLE approval (
    id            UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id     UUID NOT NULL REFERENCES tenant(id),
    submission_id UUID NOT NULL REFERENCES submission(id) ON DELETE CASCADE,
    user_id       UUID NOT NULL REFERENCES app_user(id),
    basis         VARCHAR(40) NOT NULL,
    decision      VARCHAR(40) NOT NULL,
    comment       TEXT,
    created_at    TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX idx_approval_submission ON approval (submission_id);

CREATE TABLE review_comment (
    id            UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id     UUID NOT NULL REFERENCES tenant(id),
    submission_id UUID NOT NULL REFERENCES submission(id) ON DELETE CASCADE,
    user_id       UUID NOT NULL REFERENCES app_user(id),
    path          TEXT NOT NULL,
    line          INT,
    text          TEXT NOT NULL,
    resolved      BOOLEAN NOT NULL DEFAULT false,
    created_at    TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX idx_review_comment_submission ON review_comment (submission_id);

CREATE TABLE check_run (
    id            UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id     UUID NOT NULL REFERENCES tenant(id),
    submission_id UUID NOT NULL REFERENCES submission(id) ON DELETE CASCADE,
    stage         VARCHAR(32) NOT NULL,
    status        VARCHAR(32) NOT NULL,
    started_at    TIMESTAMPTZ NOT NULL DEFAULT now(),
    finished_at   TIMESTAMPTZ
);

CREATE INDEX idx_check_run_submission ON check_run (submission_id);

CREATE TABLE check_finding (
    id            UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id     UUID NOT NULL REFERENCES tenant(id),
    check_run_id  UUID NOT NULL REFERENCES check_run(id) ON DELETE CASCADE,
    severity      VARCHAR(32) NOT NULL,
    blocking      BOOLEAN NOT NULL DEFAULT false,
    path          TEXT,
    line          INT,
    rule          VARCHAR(120) NOT NULL,
    message       TEXT NOT NULL,
    suggestion    TEXT,
    related_skill UUID REFERENCES skill(id) ON DELETE SET NULL
);

CREATE INDEX idx_check_finding_run ON check_finding (check_run_id);

CREATE TABLE revocation (
    id                  UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id           UUID NOT NULL REFERENCES tenant(id),
    version_id          UUID NOT NULL REFERENCES skill_version(id),
    reason              TEXT NOT NULL,
    revoked_by          UUID NOT NULL REFERENCES app_user(id),
    revoked_at          TIMESTAMPTZ NOT NULL DEFAULT now(),
    fixed_by_version_id UUID REFERENCES skill_version(id)
);

CREATE INDEX idx_revocation_version ON revocation (version_id);

CREATE TABLE skill_eval_attestation (
    id              UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id       UUID NOT NULL REFERENCES tenant(id),
    submission_id   UUID NOT NULL REFERENCES submission(id) ON DELETE CASCADE,
    dataset_version VARCHAR(128) NOT NULL,
    passed          BOOLEAN NOT NULL,
    content_sha256  VARCHAR(64) NOT NULL,
    recorded_by     UUID NOT NULL REFERENCES app_user(id),
    recorded_at     TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX idx_eval_attestation_sub ON skill_eval_attestation (submission_id, recorded_at DESC);

-- ------------------------------------------------------------
-- 10. Installations, Notifications, Executions, Ratings, Usage & AI Routing
-- ------------------------------------------------------------
CREATE TABLE installation (
    id                  UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id           UUID NOT NULL REFERENCES tenant(id),
    scope_id            UUID NOT NULL REFERENCES skill_scope(id) ON DELETE CASCADE,
    skill_id            UUID NOT NULL REFERENCES skill(id) ON DELETE CASCADE,
    version_range       VARCHAR(64) NOT NULL,
    resolved_version_id UUID REFERENCES skill_version(id) ON DELETE SET NULL,
    source              VARCHAR(20) NOT NULL DEFAULT 'PORTAL' CHECK (source IN ('PORTAL', 'MCP', 'CLI')),
    installed_by        UUID REFERENCES app_user(id) ON DELETE SET NULL,
    installed_at        TIMESTAMPTZ NOT NULL DEFAULT now(),
    version             BIGINT NOT NULL DEFAULT 0,
    UNIQUE (scope_id, skill_id)
);

CREATE INDEX idx_installation_scope ON installation (tenant_id, scope_id);
CREATE INDEX idx_installation_skill ON installation (skill_id);

CREATE TABLE notification (
    id         UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id  UUID NOT NULL REFERENCES tenant(id),
    user_id    UUID NOT NULL REFERENCES app_user(id) ON DELETE CASCADE,
    type       VARCHAR(64) NOT NULL,
    title      VARCHAR(255) NOT NULL,
    body       TEXT NOT NULL,
    link       TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    read_at    TIMESTAMPTZ
);

CREATE INDEX idx_notification_user ON notification (tenant_id, user_id, read_at);

CREATE TABLE skill_execution (
    id                UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id         UUID NOT NULL REFERENCES tenant(id),
    skill_id          UUID NOT NULL REFERENCES skill(id) ON DELETE CASCADE,
    version           VARCHAR(64) NOT NULL,
    user_id           UUID NOT NULL REFERENCES app_user(id) ON DELETE CASCADE,
    scope_id          UUID NOT NULL REFERENCES skill_scope(id) ON DELETE CASCADE,
    execution_type    VARCHAR(32) NOT NULL DEFAULT 'demo',
    result_status     VARCHAR(32) NOT NULL DEFAULT 'success',
    result_data       JSONB,
    execution_time_ms INT,
    created_at        TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX idx_skill_execution_skill ON skill_execution (tenant_id, skill_id);

CREATE TABLE skill_rating (
    id         UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id  UUID NOT NULL REFERENCES tenant(id),
    skill_id   UUID NOT NULL REFERENCES skill(id) ON DELETE CASCADE,
    version    VARCHAR(64) NOT NULL,
    user_id    UUID NOT NULL REFERENCES app_user(id) ON DELETE CASCADE,
    stars      INT NOT NULL CHECK (stars BETWEEN 1 AND 5),
    comment    TEXT,
    anonymous  BOOLEAN NOT NULL DEFAULT false,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (skill_id, user_id)
);

CREATE INDEX idx_skill_rating_skill ON skill_rating (tenant_id, skill_id);

CREATE TABLE skill_usage_daily (
    tenant_id   UUID NOT NULL REFERENCES tenant(id),
    skill_id    UUID NOT NULL REFERENCES skill(id) ON DELETE CASCADE,
    version     VARCHAR(64) NOT NULL,
    day         DATE NOT NULL,
    team_id     UUID NOT NULL,
    activations INT NOT NULL DEFAULT 0,
    installs    INT NOT NULL DEFAULT 0,
    PRIMARY KEY (skill_id, version, day, team_id)
);

CREATE INDEX idx_skill_usage_daily_day ON skill_usage_daily (tenant_id, day);

CREATE TABLE ai_route (
    id                UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id         UUID NOT NULL REFERENCES tenant(id),
    purpose           VARCHAR(32) NOT NULL CHECK (purpose IN ('DRAFT', 'REVIEW', 'SEMVER', 'EMBEDDING', 'EVAL', 'CHAT')),
    provider          VARCHAR(64) NOT NULL,
    model             VARCHAR(128) NOT NULL,
    temperature       DOUBLE PRECISION,
    max_tokens        INT,
    timeout_seconds   INT,
    fallback_provider VARCHAR(64),
    fallback_model    VARCHAR(128),
    updated_by        UUID REFERENCES app_user(id) ON DELETE SET NULL,
    updated_at        TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (tenant_id, purpose)
);

CREATE TABLE ai_budget_usage (
    id            UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id     UUID NOT NULL REFERENCES tenant(id),
    day           DATE NOT NULL,
    user_id       UUID,
    provider      VARCHAR(64) NOT NULL,
    model         VARCHAR(128) NOT NULL,
    purpose       VARCHAR(32) NOT NULL,
    input_tokens  BIGINT NOT NULL,
    output_tokens BIGINT NOT NULL,
    cost_eur      NUMERIC(12,6) NOT NULL,
    created_at    TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX idx_ai_budget_usage_day ON ai_budget_usage (tenant_id, day, user_id);

CREATE TABLE governance_audit_log (
    id             UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id      UUID NOT NULL REFERENCES tenant(id),
    seq            BIGINT GENERATED ALWAYS AS IDENTITY UNIQUE,
    ts             TIMESTAMPTZ NOT NULL DEFAULT now(),
    actor_id       UUID,
    actor_type     VARCHAR(32) NOT NULL,
    actor_display  VARCHAR(255),
    action         VARCHAR(64) NOT NULL,
    object_type    VARCHAR(64),
    object_id      VARCHAR(255),
    outcome        VARCHAR(32) NOT NULL,
    ip             VARCHAR(64),
    client         VARCHAR(128),
    correlation_id VARCHAR(128),
    details        JSONB NOT NULL DEFAULT '{}'::jsonb,
    prev_hash      VARCHAR(64) NOT NULL,
    hash           VARCHAR(64) NOT NULL
);

CREATE INDEX idx_gov_audit_ts ON governance_audit_log (tenant_id, ts DESC);
CREATE INDEX idx_gov_audit_actor ON governance_audit_log (tenant_id, actor_id);
CREATE INDEX idx_gov_audit_object ON governance_audit_log (tenant_id, object_type, object_id);

-- ------------------------------------------------------------
-- 11. Immutability guards for published skill versions / audit chain
-- ------------------------------------------------------------
CREATE OR REPLACE FUNCTION skill_version_guard() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF TG_OP = 'DELETE' THEN
        IF OLD.state = 'PUBLISHED' OR OLD.state = 'REVOKED' THEN
            RAISE EXCEPTION 'Veröffentlichte Versionen sind unveränderlich (DELETE verboten)';
        END IF;
        RETURN OLD;
    END IF;
    IF OLD.state = 'PUBLISHED' OR OLD.state = 'REVOKED' THEN
        IF (NEW.id, NEW.tenant_id, NEW.skill_id, NEW.version, NEW.channel, NEW.description,
            NEW.content_markdown, NEW.frontmatter, NEW.changelog, NEW.content_sha256,
            NEW.bundle_ref, NEW.platforms, NEW.submission_id, NEW.published_at, NEW.published_by)
           IS DISTINCT FROM
           (OLD.id, OLD.tenant_id, OLD.skill_id, OLD.version, OLD.channel, OLD.description,
            OLD.content_markdown, OLD.frontmatter, OLD.changelog, OLD.content_sha256,
            OLD.bundle_ref, OLD.platforms, OLD.submission_id, OLD.published_at, OLD.published_by) THEN
            RAISE EXCEPTION 'Veröffentlichte Versionen sind unveränderlich (nur state/tpr_version_id darf wechseln)';
        END IF;
        IF OLD.state = 'REVOKED' AND NEW.state <> 'REVOKED' THEN
            RAISE EXCEPTION 'Eine gesperrte Version kann nicht entsperrt werden';
        END IF;
    END IF;
    RETURN NEW;
END $$;

CREATE TRIGGER trg_skill_version_guard
    BEFORE UPDATE OR DELETE ON skill_version
    FOR EACH ROW EXECUTE FUNCTION skill_version_guard();

-- ------------------------------------------------------------
-- 12. ENABLE + FORCE Row-Level Security & Grant DML to tpr_app
-- ------------------------------------------------------------
DO $$
DECLARE
    tbl TEXT;
    tables TEXT[] := ARRAY[
        'team', 'team_membership', 'skill_scope', 'skill_scope_membership',
        'skill_category', 'skill', 'skill_version', 'skill_file', 'skill_embedding',
        'skill_comment', 'skill_like', 'skill_watch',
        'personal_skill', 'personal_skill_version',
        'discover_repo', 'user_favorite_repo', 'user_favorite_skill',
        'eval_run', 'rule_proposal',
        'bundle_blob', 'submission', 'submission_file', 'approval', 'review_comment',
        'check_run', 'check_finding', 'revocation', 'skill_eval_attestation',
        'installation', 'notification', 'skill_execution', 'skill_rating',
        'skill_usage_daily', 'ai_route', 'ai_budget_usage', 'governance_audit_log'
    ];
BEGIN
    FOREACH tbl IN ARRAY tables LOOP
        EXECUTE format('ALTER TABLE %I ENABLE ROW LEVEL SECURITY', tbl);
        EXECUTE format('ALTER TABLE %I FORCE ROW LEVEL SECURITY', tbl);
        EXECUTE format(
            'CREATE POLICY tenant_isolation ON %I FOR ALL ' ||
            'USING (tenant_id = NULLIF(current_setting(''app.current_tenant_id'', true), '''')::uuid) ' ||
            'WITH CHECK (tenant_id = NULLIF(current_setting(''app.current_tenant_id'', true), '''')::uuid)',
            tbl
        );
        EXECUTE format('GRANT SELECT, INSERT, UPDATE, DELETE ON %I TO tpr_app', tbl);
    END LOOP;
END $$;

GRANT USAGE, SELECT ON SEQUENCE submission_seq TO tpr_app;
GRANT USAGE, SELECT ON ALL SEQUENCES IN SCHEMA public TO tpr_app;
