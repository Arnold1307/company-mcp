-- ============================================================
-- Tenant
-- ============================================================
INSERT INTO tenant (id, slug, name) VALUES
    ('a1a1a1a1-0000-4000-8000-000000000001', 'adesso', 'adesso SE');

-- Set tenant context for subsequent inserts (RLS requires it on FORCE tables)
SELECT set_config('app.current_tenant_id', 'a1a1a1a1-0000-4000-8000-000000000001', true);

-- ============================================================
-- Projects
-- ============================================================
INSERT INTO project (id, tenant_id, slug, name) VALUES
    ('b2b2b2b2-0000-4000-8000-000000000001', 'a1a1a1a1-0000-4000-8000-000000000001', 'demo-shop', 'Demo Shop'),
    ('b2b2b2b2-0000-4000-8000-000000000002', 'a1a1a1a1-0000-4000-8000-000000000001', 'backend-api', 'Backend API');

-- ============================================================
-- Users (password_hash is bcrypt of 'test' — not used for Stage 1 auth)
-- ============================================================
INSERT INTO app_user (id, tenant_id, username, email, password_hash) VALUES
    ('c3c3c3c3-0000-4000-8000-000000000001', 'a1a1a1a1-0000-4000-8000-000000000001', 'alice', 'alice@adesso.de',
     '$2a$10$abcdefghijklmnopqrstuuABCDEFGHIJKLMNOPQRSTUVWXYZ012'),
    ('c3c3c3c3-0000-4000-8000-000000000002', 'a1a1a1a1-0000-4000-8000-000000000001', 'bob', 'bob@adesso.de',
     '$2a$10$abcdefghijklmnopqrstuuABCDEFGHIJKLMNOPQRSTUVWXYZ012'),
    ('c3c3c3c3-0000-4000-8000-000000000003', 'a1a1a1a1-0000-4000-8000-000000000001', 'carol', 'carol@adesso.de',
     '$2a$10$abcdefghijklmnopqrstuuABCDEFGHIJKLMNOPQRSTUVWXYZ012');

-- ============================================================
-- Role Bindings
-- ============================================================
INSERT INTO role_binding (id, tenant_id, user_id, scope_type, scope_id, role) VALUES
    -- alice: ADMIN on TENANT
    ('d4d4d4d4-0000-4000-8000-000000000001', 'a1a1a1a1-0000-4000-8000-000000000001',
     'c3c3c3c3-0000-4000-8000-000000000001', 'TENANT', 'a1a1a1a1-0000-4000-8000-000000000001', 'ADMIN'),
    -- bob: EDITOR on demo-shop
    ('d4d4d4d4-0000-4000-8000-000000000002', 'a1a1a1a1-0000-4000-8000-000000000001',
     'c3c3c3c3-0000-4000-8000-000000000002', 'PROJECT', 'b2b2b2b2-0000-4000-8000-000000000001', 'EDITOR'),
    -- bob: VIEWER on backend-api
    ('d4d4d4d4-0000-4000-8000-000000000003', 'a1a1a1a1-0000-4000-8000-000000000001',
     'c3c3c3c3-0000-4000-8000-000000000002', 'PROJECT', 'b2b2b2b2-0000-4000-8000-000000000002', 'VIEWER');

-- ============================================================
-- Personal Access Tokens
-- Token values: ccr_ + 40 hex chars. SHA-256 hash stored.
-- ============================================================
INSERT INTO personal_access_token (id, tenant_id, user_id, name, token_hash, token_prefix) VALUES
    ('e5e5e5e5-0000-4000-8000-000000000001', 'a1a1a1a1-0000-4000-8000-000000000001',
     'c3c3c3c3-0000-4000-8000-000000000001', 'alice-dev-token',
     encode(digest('ccr_aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa', 'sha256'), 'hex'), 'ccr_aaaa'),
    ('e5e5e5e5-0000-4000-8000-000000000002', 'a1a1a1a1-0000-4000-8000-000000000001',
     'c3c3c3c3-0000-4000-8000-000000000002', 'bob-dev-token',
     encode(digest('ccr_bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb', 'sha256'), 'hex'), 'ccr_bbbb'),
    ('e5e5e5e5-0000-4000-8000-000000000003', 'a1a1a1a1-0000-4000-8000-000000000001',
     'c3c3c3c3-0000-4000-8000-000000000003', 'carol-dev-token',
     encode(digest('ccr_cccccccccccccccccccccccccccccccccccccccc', 'sha256'), 'hex'), 'ccr_cccc');

-- ============================================================
-- TPR Items (9 items from the seed matrix)
-- ============================================================

-- 1. company-style-guide: TENANT scope, PFLICHT
INSERT INTO tpr_item (id, tenant_id, name, display_name, description, type, scope_type, scope_id, enforcement, created_by) VALUES
    ('f6f6f6f6-0000-4000-8000-000000000001', 'a1a1a1a1-0000-4000-8000-000000000001',
     'company-style-guide', 'Company Style Guide', 'Mandatory company-wide coding standards', 'PROMPT',
     'TENANT', 'a1a1a1a1-0000-4000-8000-000000000001', 'PFLICHT', 'c3c3c3c3-0000-4000-8000-000000000001');

-- 2. security-scanner: TENANT scope, STANDARD
INSERT INTO tpr_item (id, tenant_id, name, display_name, description, type, scope_type, scope_id, enforcement, created_by) VALUES
    ('f6f6f6f6-0000-4000-8000-000000000002', 'a1a1a1a1-0000-4000-8000-000000000001',
     'security-scanner', 'Security Scanner', 'Scans code for security vulnerabilities', 'TOOL',
     'TENANT', 'a1a1a1a1-0000-4000-8000-000000000001', 'STANDARD', 'c3c3c3c3-0000-4000-8000-000000000001');

-- 3. experimental-linter: TENANT scope, OPTIONAL
INSERT INTO tpr_item (id, tenant_id, name, display_name, description, type, scope_type, scope_id, enforcement, created_by) VALUES
    ('f6f6f6f6-0000-4000-8000-000000000003', 'a1a1a1a1-0000-4000-8000-000000000001',
     'experimental-linter', 'Experimental Linter', 'Experimental code linting rules', 'TOOL',
     'TENANT', 'a1a1a1a1-0000-4000-8000-000000000001', 'OPTIONAL', 'c3c3c3c3-0000-4000-8000-000000000001');

-- 4. code-formatter: TENANT scope, STANDARD (precedence test — same name exists at PROJECT)
INSERT INTO tpr_item (id, tenant_id, name, display_name, description, type, scope_type, scope_id, enforcement, created_by) VALUES
    ('f6f6f6f6-0000-4000-8000-000000000004', 'a1a1a1a1-0000-4000-8000-000000000001',
     'code-formatter', 'Code Formatter (Tenant)', 'Tenant-wide code formatting rules', 'RESOURCE',
     'TENANT', 'a1a1a1a1-0000-4000-8000-000000000001', 'STANDARD', 'c3c3c3c3-0000-4000-8000-000000000001');

-- 5. shop-deploy: PROJECT (demo-shop) scope, STANDARD
INSERT INTO tpr_item (id, tenant_id, name, display_name, description, type, scope_type, scope_id, enforcement, created_by) VALUES
    ('f6f6f6f6-0000-4000-8000-000000000005', 'a1a1a1a1-0000-4000-8000-000000000001',
     'shop-deploy', 'Shop Deploy', 'Deployment procedure for demo-shop', 'PROMPT',
     'PROJECT', 'b2b2b2b2-0000-4000-8000-000000000001', 'STANDARD', 'c3c3c3c3-0000-4000-8000-000000000001');

-- 6. code-formatter: PROJECT (demo-shop) scope, STANDARD (precedence: PROJECT > TENANT)
INSERT INTO tpr_item (id, tenant_id, name, display_name, description, type, scope_type, scope_id, enforcement, created_by) VALUES
    ('f6f6f6f6-0000-4000-8000-000000000006', 'a1a1a1a1-0000-4000-8000-000000000001',
     'code-formatter', 'Code Formatter (Project)', 'Project-specific code formatting', 'RESOURCE',
     'PROJECT', 'b2b2b2b2-0000-4000-8000-000000000001', 'STANDARD', 'c3c3c3c3-0000-4000-8000-000000000001');

-- 7. carol-snippet: USER (carol) scope, STANDARD
INSERT INTO tpr_item (id, tenant_id, name, display_name, description, type, scope_type, scope_id, enforcement, created_by) VALUES
    ('f6f6f6f6-0000-4000-8000-000000000007', 'a1a1a1a1-0000-4000-8000-000000000001',
     'carol-snippet', 'Carol Snippet', 'Carol''s personal code snippet', 'RESOURCE',
     'USER', 'c3c3c3c3-0000-4000-8000-000000000003', 'STANDARD', 'c3c3c3c3-0000-4000-8000-000000000003');

-- 8. company-style-guide: USER (bob) scope, STANDARD — PFLICHT override test
INSERT INTO tpr_item (id, tenant_id, name, display_name, description, type, scope_type, scope_id, enforcement, created_by) VALUES
    ('f6f6f6f6-0000-4000-8000-000000000008', 'a1a1a1a1-0000-4000-8000-000000000001',
     'company-style-guide', 'My Style Guide', 'Bob''s personal style override (should be overridden by PFLICHT)', 'PROMPT',
     'USER', 'c3c3c3c3-0000-4000-8000-000000000002', 'STANDARD', 'c3c3c3c3-0000-4000-8000-000000000002');

-- 9. experimental-linter: PROJECT (demo-shop) scope, OPTIONAL
INSERT INTO tpr_item (id, tenant_id, name, display_name, description, type, scope_type, scope_id, enforcement, created_by) VALUES
    ('f6f6f6f6-0000-4000-8000-000000000009', 'a1a1a1a1-0000-4000-8000-000000000001',
     'experimental-linter', 'Experimental Linter (Project)', 'Project-specific experimental linting', 'TOOL',
     'PROJECT', 'b2b2b2b2-0000-4000-8000-000000000001', 'OPTIONAL', 'c3c3c3c3-0000-4000-8000-000000000001');

-- ============================================================
-- Versions (one PUBLISHED STABLE version per item)
-- ============================================================
INSERT INTO tpr_item_version (id, tenant_id, item_id, version_number, channel, lifecycle, content_type, content) VALUES
    ('17171717-0000-4000-8000-000000000001', 'a1a1a1a1-0000-4000-8000-000000000001',
     'f6f6f6f6-0000-4000-8000-000000000001', '1.0.0', 'STABLE', 'PUBLISHED', 'PROMPT_TEMPLATE',
     'You MUST follow the adesso company style guide. Use clear variable names, write JavaDoc for public methods, and follow the package structure conventions.'),

    ('17171717-0000-4000-8000-000000000002', 'a1a1a1a1-0000-4000-8000-000000000001',
     'f6f6f6f6-0000-4000-8000-000000000002', '1.0.0', 'STABLE', 'PUBLISHED', 'TOOL_DEFINITION',
     '{"name":"security-scanner","description":"Scans code for OWASP Top 10 vulnerabilities","inputSchema":{"type":"object","properties":{"path":{"type":"string","description":"File path to scan"}},"required":["path"]}}'),

    ('17171717-0000-4000-8000-000000000003', 'a1a1a1a1-0000-4000-8000-000000000001',
     'f6f6f6f6-0000-4000-8000-000000000003', '1.0.0', 'STABLE', 'PUBLISHED', 'TOOL_DEFINITION',
     '{"name":"experimental-linter","description":"Experimental linting rules","inputSchema":{"type":"object","properties":{"code":{"type":"string"}},"required":["code"]}}'),

    ('17171717-0000-4000-8000-000000000004', 'a1a1a1a1-0000-4000-8000-000000000001',
     'f6f6f6f6-0000-4000-8000-000000000004', '1.0.0', 'STABLE', 'PUBLISHED', 'RESOURCE_TEXT',
     'Tenant-wide code formatting: 4-space indent, 120-char line limit, K&R brace style.'),

    ('17171717-0000-4000-8000-000000000005', 'a1a1a1a1-0000-4000-8000-000000000001',
     'f6f6f6f6-0000-4000-8000-000000000005', '1.0.0', 'STABLE', 'PUBLISHED', 'PROMPT_TEMPLATE',
     'To deploy demo-shop: 1) Run mvn package, 2) Push to registry, 3) kubectl apply -f k8s/demo-shop.yml'),

    ('17171717-0000-4000-8000-000000000006', 'a1a1a1a1-0000-4000-8000-000000000001',
     'f6f6f6f6-0000-4000-8000-000000000006', '1.0.0', 'STABLE', 'PUBLISHED', 'RESOURCE_TEXT',
     'Project-specific formatting: 2-space indent, 100-char line limit, Allman brace style.'),

    ('17171717-0000-4000-8000-000000000007', 'a1a1a1a1-0000-4000-8000-000000000001',
     'f6f6f6f6-0000-4000-8000-000000000007', '1.0.0', 'STABLE', 'PUBLISHED', 'RESOURCE_TEXT',
     'Carol''s personal snippet: useful boilerplate for Spring Boot controllers.'),

    ('17171717-0000-4000-8000-000000000008', 'a1a1a1a1-0000-4000-8000-000000000001',
     'f6f6f6f6-0000-4000-8000-000000000008', '1.0.0', 'STABLE', 'PUBLISHED', 'PROMPT_TEMPLATE',
     'Bob''s custom style guide — relaxed formatting, no strict JavaDoc requirement.'),

    ('17171717-0000-4000-8000-000000000009', 'a1a1a1a1-0000-4000-8000-000000000001',
     'f6f6f6f6-0000-4000-8000-000000000009', '1.0.0', 'STABLE', 'PUBLISHED', 'TOOL_DEFINITION',
     '{"name":"experimental-linter-project","description":"Project-level experimental linting","inputSchema":{"type":"object","properties":{"code":{"type":"string"}},"required":["code"]}}');

-- ============================================================
-- Subscriptions
-- ============================================================
INSERT INTO subscription (id, tenant_id, user_id, item_id, opted_in) VALUES
    -- bob opted OUT of security-scanner (STANDARD → won't appear for bob)
    ('28282828-0000-4000-8000-000000000001', 'a1a1a1a1-0000-4000-8000-000000000001',
     'c3c3c3c3-0000-4000-8000-000000000002', 'f6f6f6f6-0000-4000-8000-000000000002', false),
    -- carol opted IN to experimental-linter TENANT (OPTIONAL → will appear for carol)
    ('28282828-0000-4000-8000-000000000002', 'a1a1a1a1-0000-4000-8000-000000000001',
     'c3c3c3c3-0000-4000-8000-000000000003', 'f6f6f6f6-0000-4000-8000-000000000003', true);
