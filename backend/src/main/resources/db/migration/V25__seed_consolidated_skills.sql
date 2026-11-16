-- ============================================================
-- V25: Seed Data for Consolidated Skill Governance, Personal Skills,
--      Discover Repositories, Rule Proposals, Submissions & AI Routes
--      (Tenant: adesso SE = a1a1a1a1-0000-4000-8000-000000000001)
-- ============================================================

SELECT set_config('app.current_tenant_id', 'a1a1a1a1-0000-4000-8000-000000000001', true);

-- ------------------------------------------------------------
-- 1. Teams & Team Memberships
-- ------------------------------------------------------------
INSERT INTO team (id, tenant_id, name, description) VALUES
    ('11111111-0000-4000-8000-000000000201', 'a1a1a1a1-0000-4000-8000-000000000001', 'Engineering', 'Core software engineering guild'),
    ('11111111-0000-4000-8000-000000000202', 'a1a1a1a1-0000-4000-8000-000000000001', 'DevOps', 'Cloud infrastructure, CI/CD & SRE'),
    ('11111111-0000-4000-8000-000000000203', 'a1a1a1a1-0000-4000-8000-000000000001', 'Security-Team', 'Application security & governance'),
    ('11111111-0000-4000-8000-000000000204', 'a1a1a1a1-0000-4000-8000-000000000001', 'QA-Guild', 'Quality assurance & test automation'),
    ('11111111-0000-4000-8000-000000000205', 'a1a1a1a1-0000-4000-8000-000000000001', 'Plattform-Team', 'Internal developer platform & AI tooling')
ON CONFLICT DO NOTHING;

INSERT INTO team_membership (tenant_id, team_id, user_id) VALUES
    ('a1a1a1a1-0000-4000-8000-000000000001', '11111111-0000-4000-8000-000000000201', 'c3c3c3c3-0000-4000-8000-000000000001'),
    ('a1a1a1a1-0000-4000-8000-000000000001', '11111111-0000-4000-8000-000000000203', 'c3c3c3c3-0000-4000-8000-000000000001'),
    ('a1a1a1a1-0000-4000-8000-000000000001', '11111111-0000-4000-8000-000000000201', 'c3c3c3c3-0000-4000-8000-000000000002'),
    ('a1a1a1a1-0000-4000-8000-000000000001', '11111111-0000-4000-8000-000000000202', 'c3c3c3c3-0000-4000-8000-000000000002'),
    ('a1a1a1a1-0000-4000-8000-000000000001', '11111111-0000-4000-8000-000000000204', 'c3c3c3c3-0000-4000-8000-000000000003')
ON CONFLICT DO NOTHING;

-- ------------------------------------------------------------
-- 2. Scopes (Company + Seeded Projects)
-- ------------------------------------------------------------
INSERT INTO skill_scope (id, tenant_id, level, key, name, mcp_path, project_id, owner_user_id) VALUES
    ('22222222-0000-4000-8000-000000000301', 'a1a1a1a1-0000-4000-8000-000000000001', 'COMPANY', 'ADESSO', 'adesso SE (Company)', '/mcp/adesso', NULL, NULL),
    ('22222222-0000-4000-8000-000000000302', 'a1a1a1a1-0000-4000-8000-000000000001', 'PROJECT', 'DEMO-SHOP', 'Demo Shop', '/mcp/demo-shop', 'b2b2b2b2-0000-4000-8000-000000000001', NULL),
    ('22222222-0000-4000-8000-000000000303', 'a1a1a1a1-0000-4000-8000-000000000001', 'PROJECT', 'BACKEND-API', 'Backend API', '/mcp/backend-api', 'b2b2b2b2-0000-4000-8000-000000000002', NULL)
ON CONFLICT DO NOTHING;

INSERT INTO skill_scope_membership (tenant_id, scope_id, user_id, role) VALUES
    ('a1a1a1a1-0000-4000-8000-000000000001', '22222222-0000-4000-8000-000000000302', 'c3c3c3c3-0000-4000-8000-000000000002', 'MAINTAINER'),
    ('a1a1a1a1-0000-4000-8000-000000000001', '22222222-0000-4000-8000-000000000303', 'c3c3c3c3-0000-4000-8000-000000000002', 'MEMBER'),
    ('a1a1a1a1-0000-4000-8000-000000000001', '22222222-0000-4000-8000-000000000302', 'c3c3c3c3-0000-4000-8000-000000000003', 'MEMBER')
ON CONFLICT DO NOTHING;

-- ------------------------------------------------------------
-- 3. Categories
-- ------------------------------------------------------------
INSERT INTO skill_category (id, tenant_id, key, label, owner_team_id, sort_order, chip) VALUES
    ('33333333-0000-4000-8000-000000000401', 'a1a1a1a1-0000-4000-8000-000000000001', 'backend', 'Backend', '11111111-0000-4000-8000-000000000201', 1, true),
    ('33333333-0000-4000-8000-000000000402', 'a1a1a1a1-0000-4000-8000-000000000001', 'frontend', 'Frontend', '11111111-0000-4000-8000-000000000201', 2, true),
    ('33333333-0000-4000-8000-000000000403', 'a1a1a1a1-0000-4000-8000-000000000001', 'testing', 'Testing', '11111111-0000-4000-8000-000000000204', 3, true),
    ('33333333-0000-4000-8000-000000000404', 'a1a1a1a1-0000-4000-8000-000000000001', 'security', 'Security', '11111111-0000-4000-8000-000000000203', 4, true),
    ('33333333-0000-4000-8000-000000000405', 'a1a1a1a1-0000-4000-8000-000000000001', 'devops', 'DevOps', '11111111-0000-4000-8000-000000000202', 5, true),
    ('33333333-0000-4000-8000-000000000406', 'a1a1a1a1-0000-4000-8000-000000000001', 'requirements', 'Requirements', '11111111-0000-4000-8000-000000000205', 6, true),
    ('33333333-0000-4000-8000-000000000407', 'a1a1a1a1-0000-4000-8000-000000000001', 'product', 'Product', '11111111-0000-4000-8000-000000000205', 7, true),
    ('33333333-0000-4000-8000-000000000408', 'a1a1a1a1-0000-4000-8000-000000000001', 'docs', 'Docs', '11111111-0000-4000-8000-000000000205', 8, true),
    ('33333333-0000-4000-8000-000000000409', 'a1a1a1a1-0000-4000-8000-000000000001', 'other', 'Sonstiges', '11111111-0000-4000-8000-000000000205', 9, false)
ON CONFLICT DO NOTHING;

-- ------------------------------------------------------------
-- 4. Governed Skills + Versions + Files
-- ------------------------------------------------------------
INSERT INTO skill (id, tenant_id, name, scope_id, category_id, owner_team_id, created_by, tpr_item_id, status, verified, quality_score, rating_avg, rating_count, roles) VALUES
    ('44444444-0000-4000-8000-000000000501', 'a1a1a1a1-0000-4000-8000-000000000001',
     'spring-boot-architecture-pro', '22222222-0000-4000-8000-000000000301', '33333333-0000-4000-8000-000000000401',
     '11111111-0000-4000-8000-000000000201', 'c3c3c3c3-0000-4000-8000-000000000001', NULL,
     'ACTIVE', true, 96, 4.80, 12, ARRAY['DEV','ARCH']),
    ('44444444-0000-4000-8000-000000000502', 'a1a1a1a1-0000-4000-8000-000000000001',
     'angular-signals-architecture', '22222222-0000-4000-8000-000000000301', '33333333-0000-4000-8000-000000000402',
     '11111111-0000-4000-8000-000000000201', 'c3c3c3c3-0000-4000-8000-000000000002', NULL,
     'ACTIVE', true, 94, 4.65, 8, ARRAY['DEV']),
    ('44444444-0000-4000-8000-000000000503', 'a1a1a1a1-0000-4000-8000-000000000001',
     'owasp-api-security-audit', '22222222-0000-4000-8000-000000000301', '33333333-0000-4000-8000-000000000404',
     '11111111-0000-4000-8000-000000000203', 'c3c3c3c3-0000-4000-8000-000000000001', 'f6f6f6f6-0000-4000-8000-000000000002',
     'ACTIVE', true, 98, 4.90, 15, ARRAY['DEV','SEC']),
    ('44444444-0000-4000-8000-000000000504', 'a1a1a1a1-0000-4000-8000-000000000001',
     'playwright-e2e-framework', '22222222-0000-4000-8000-000000000302', '33333333-0000-4000-8000-000000000403',
     '11111111-0000-4000-8000-000000000204', 'c3c3c3c3-0000-4000-8000-000000000002', NULL,
     'ACTIVE', true, 91, 4.50, 6, ARRAY['QA','DEV']),
    ('44444444-0000-4000-8000-000000000505', 'a1a1a1a1-0000-4000-8000-000000000001',
     'company-style-guide', '22222222-0000-4000-8000-000000000301', '33333333-0000-4000-8000-000000000408',
     '11111111-0000-4000-8000-000000000205', 'c3c3c3c3-0000-4000-8000-000000000001', 'f6f6f6f6-0000-4000-8000-000000000001',
     'ACTIVE', true, 99, 4.75, 20, ARRAY['DEV','ARCH','QA'])
ON CONFLICT DO NOTHING;

INSERT INTO skill_version (id, tenant_id, skill_id, version, version_number, channel, state, title, description, content_markdown, frontmatter, changelog, content_sha256, platforms, security_score, security_findings, tpr_version_id, published_by) VALUES
    ('55555555-0000-4000-8000-000000000601', 'a1a1a1a1-0000-4000-8000-000000000001',
     '44444444-0000-4000-8000-000000000501', '1.2.0', 1, 'STABLE', 'PUBLISHED',
     'Spring Boot 4 & Virtual Threads',
     'Hexagonale Architektur, Java 21 Virtual Threads, RFC 7807 ProblemDetail und PostgreSQL FORCE RLS.',
     E'---\nname: spring-boot-architecture-pro\ndescription: "Architectural guidelines for Spring Boot with Java 21 Virtual Threads and PostgreSQL FORCE RLS."\nlicense: MIT\n---\n\n# Spring Boot Production Architecture\n\n## Regeln\n1. `spring.threads.virtual.enabled=true` für hohe Nebenläufigkeit.\n2. PostgreSQL Row-Level Security (`FORCE ROW LEVEL SECURITY`) in jedem Mandanten-Kontext aktivieren.\n3. RFC 7807 `ProblemDetail` über `@RestControllerAdvice`.',
     '{"name":"spring-boot-architecture-pro","license":"MIT"}'::jsonb,
     'Initial consolidated governance release',
     'e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855',
     ARRAY['claude-code','cursor','codex'], 100, 'Keine sicherheitsrelevanten Befunde.', NULL, 'c3c3c3c3-0000-4000-8000-000000000001'),
    ('55555555-0000-4000-8000-000000000602', 'a1a1a1a1-0000-4000-8000-000000000001',
     '44444444-0000-4000-8000-000000000502', '1.0.0', 1, 'STABLE', 'PUBLISHED',
     'Angular Signals Architecture',
     'Standalone Components, Signals, computed() und zoneless-kompatible State-Patterns für Angular 22.',
     E'---\nname: angular-signals-architecture\ndescription: "Best practices for Angular 22 standalone components and Signals."\nlicense: MIT\n---\n\n# Angular Signals Architecture\n\n## Leitlinien\n- Bevorzuge `signal()` und `computed()` gegenüber manuellen `BehaviorSubject` Ketten.\n- Verwende `@if`, `@for` mit explizitem `track` und `inject()` statt Constructor-DI.',
     '{"name":"angular-signals-architecture","license":"MIT"}'::jsonb,
     'Initial release for Angular 22 frontend',
     'a1b2c3d498fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b802',
     ARRAY['claude-code','cursor'], 100, 'Keine Befunde.', NULL, 'c3c3c3c3-0000-4000-8000-000000000002'),
    ('55555555-0000-4000-8000-000000000603', 'a1a1a1a1-0000-4000-8000-000000000001',
     '44444444-0000-4000-8000-000000000503', '2.0.0', 2, 'STABLE', 'PUBLISHED',
     'OWASP API Security Top 10 Audit',
     'Systematischer Review-Leitfaden gegen BOLA, SSRF, Mass Assignment und Prompt Injection.',
     E'---\nname: owasp-api-security-audit\ndescription: "OWASP API Security Top 10 and AI Prompt-Injection checklist."\nlicense: Apache-2.0\n---\n\n# OWASP API Security Audit\n\n1. Broken Object Level Authorization (Tenant-Isolation + RLS prüfen).\n2. SSRF Schutz auf externen Webhooks und Git-Provider-Aufrufen.',
     '{"name":"owasp-api-security-audit","license":"Apache-2.0"}'::jsonb,
     'Added AI prompt-injection rules',
     'b2c3d4e598fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b803',
     ARRAY['claude-code','cursor','codex'], 100, 'Verified by Security-Team.', '17171717-0000-4000-8000-000000000002', 'c3c3c3c3-0000-4000-8000-000000000001'),
    ('55555555-0000-4000-8000-000000000604', 'a1a1a1a1-0000-4000-8000-000000000001',
     '44444444-0000-4000-8000-000000000504', '1.1.0', 1, 'STABLE', 'PUBLISHED',
     'Playwright E2E Framework',
     'Page-Object-Patterns, stabile Locator-Strategien und CI-Integration für Demo Shop.',
     E'---\nname: playwright-e2e-framework\ndescription: "Playwright E2E testing patterns for Angular applications."\nlicense: MIT\n---\n\n# Playwright E2E Framework\n\nNutze `getByRole` und `data-testid` statt fragiler CSS-Selektoren.',
     '{"name":"playwright-e2e-framework","license":"MIT"}'::jsonb,
     'Updated locator guidance',
     'c3d4e5f698fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b804',
     ARRAY['claude-code'], 98, 'Low informational note only.', NULL, 'c3c3c3c3-0000-4000-8000-000000000002'),
    ('55555555-0000-4000-8000-000000000605', 'a1a1a1a1-0000-4000-8000-000000000001',
     '44444444-0000-4000-8000-000000000505', '1.0.0', 1, 'STABLE', 'PUBLISHED',
     'Company Style Guide',
     'Verbindliche Unternehmens-Richtlinien für Codequalität, Dokumentation und Package-Struktur.',
     E'---\nname: company-style-guide\ndescription: "Mandatory company-wide coding standards synced with MCP runtime."\nlicense: MIT\n---\n\n# Company Style Guide\n\nYou MUST follow the adesso company style guide. Use clear variable names, write JavaDoc for public methods, and follow package conventions.',
     '{"name":"company-style-guide","license":"MIT"}'::jsonb,
     'Linked with TPR MCP runtime item',
     'd4e5f6a798fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b805',
     ARRAY['claude-code','cursor','codex'], 100, 'Verified mandatory standard.', '17171717-0000-4000-8000-000000000001', 'c3c3c3c3-0000-4000-8000-000000000001')
ON CONFLICT DO NOTHING;

UPDATE skill SET current_version_id = '55555555-0000-4000-8000-000000000601' WHERE id = '44444444-0000-4000-8000-000000000501';
UPDATE skill SET current_version_id = '55555555-0000-4000-8000-000000000602' WHERE id = '44444444-0000-4000-8000-000000000502';
UPDATE skill SET current_version_id = '55555555-0000-4000-8000-000000000603' WHERE id = '44444444-0000-4000-8000-000000000503';
UPDATE skill SET current_version_id = '55555555-0000-4000-8000-000000000604' WHERE id = '44444444-0000-4000-8000-000000000504';
UPDATE skill SET current_version_id = '55555555-0000-4000-8000-000000000605' WHERE id = '44444444-0000-4000-8000-000000000505';

INSERT INTO skill_file (tenant_id, version_id, path, media_type, size_bytes, content) VALUES
    ('a1a1a1a1-0000-4000-8000-000000000001', '55555555-0000-4000-8000-000000000601', 'SKILL.md', 'text/markdown', 340,
     E'---\nname: spring-boot-architecture-pro\ndescription: "Architectural guidelines for Spring Boot with Java 21 Virtual Threads and PostgreSQL FORCE RLS."\nlicense: MIT\n---\n\n# Spring Boot Production Architecture\n\n## Regeln\n1. `spring.threads.virtual.enabled=true` für hohe Nebenläufigkeit.\n2. PostgreSQL Row-Level Security (`FORCE ROW LEVEL SECURITY`) in jedem Mandanten-Kontext aktivieren.\n3. RFC 7807 `ProblemDetail` über `@RestControllerAdvice`.'),
    ('a1a1a1a1-0000-4000-8000-000000000001', '55555555-0000-4000-8000-000000000602', 'SKILL.md', 'text/markdown', 260,
     E'---\nname: angular-signals-architecture\ndescription: "Best practices for Angular 22 standalone components and Signals."\nlicense: MIT\n---\n\n# Angular Signals Architecture\n\n## Leitlinien\n- Bevorzuge `signal()` und `computed()` gegenüber manuellen `BehaviorSubject` Ketten.\n- Verwende `@if`, `@for` mit explizitem `track` und `inject()` statt Constructor-DI.'),
    ('a1a1a1a1-0000-4000-8000-000000000001', '55555555-0000-4000-8000-000000000603', 'SKILL.md', 'text/markdown', 240,
     E'---\nname: owasp-api-security-audit\ndescription: "OWASP API Security Top 10 and AI Prompt-Injection checklist."\nlicense: Apache-2.0\n---\n\n# OWASP API Security Audit\n\n1. Broken Object Level Authorization (Tenant-Isolation + RLS prüfen).\n2. SSRF Schutz auf externen Webhooks und Git-Provider-Aufrufen.'),
    ('a1a1a1a1-0000-4000-8000-000000000001', '55555555-0000-4000-8000-000000000604', 'SKILL.md', 'text/markdown', 210,
     E'---\nname: playwright-e2e-framework\ndescription: "Playwright E2E testing patterns for Angular applications."\nlicense: MIT\n---\n\n# Playwright E2E Framework\n\nNutze `getByRole` und `data-testid` statt fragiler CSS-Selektoren.'),
    ('a1a1a1a1-0000-4000-8000-000000000001', '55555555-0000-4000-8000-000000000605', 'SKILL.md', 'text/markdown', 250,
     E'---\nname: company-style-guide\ndescription: "Mandatory company-wide coding standards synced with MCP runtime."\nlicense: MIT\n---\n\n# Company Style Guide\n\nYou MUST follow the adesso company style guide. Use clear variable names, write JavaDoc for public methods, and follow package conventions.')
ON CONFLICT DO NOTHING;

-- ------------------------------------------------------------
-- 5. Personal Skills & Initial Version History
-- ------------------------------------------------------------
INSERT INTO personal_skill (id, tenant_id, user_id, name, description, trigger_context, content_markdown, active_version_number) VALUES
    ('66666666-0000-4000-8000-000000000701', 'a1a1a1a1-0000-4000-8000-000000000001',
     'c3c3c3c3-0000-4000-8000-000000000001',
     'code-review-checklist',
     'Persönliche Checkliste für Pull-Request-Reviews inkl. RLS- und Performance-Checks',
     'Bei jedem PR Review im Backend-Repository',
     E'---\nname: code-review-checklist\ndescription: "PR Review Checklist"\n---\n\n# PR Review Checkliste\n- [ ] TenantContext in Transaktionen aktiviert?\n- [ ] Keine N+1 Queries?\n- [ ] Unit- und Integrationstests grün?',
     1),
    ('66666666-0000-4000-8000-000000000702', 'a1a1a1a1-0000-4000-8000-000000000001',
     'c3c3c3c3-0000-4000-8000-000000000002',
     'demo-shop-checkout-helper',
     'Entwurf für Zahlungs-Retry-Regeln im Demo-Shop',
     'Bei Änderungen im Checkout-Service',
     E'---\nname: demo-shop-checkout-helper\ndescription: "Checkout Idempotency Guidelines"\n---\n\n# Checkout Idempotency\nVerwende immer einen Idempotency-Key pro Zahlungsvorgang.',
     1)
ON CONFLICT DO NOTHING;

INSERT INTO personal_skill_version (tenant_id, personal_skill_id, version_number, name, description, trigger_context, content_markdown)
SELECT tenant_id, id, 1, name, description, trigger_context, content_markdown
FROM personal_skill
ON CONFLICT DO NOTHING;

-- ------------------------------------------------------------
-- 6. Discover Repositories
-- ------------------------------------------------------------
INSERT INTO discover_repo (id, tenant_id, full_name, display_name, description, curated_order) VALUES
    ('77777777-0000-4000-8000-000000000801', 'a1a1a1a1-0000-4000-8000-000000000001',
     'onmyway133/skill-studio', 'Skill Studio Official Repositories',
     'Kuratierte Sammlung produktiver Claude-Code- und KI-Agenten-Skills.', 1)
ON CONFLICT DO NOTHING;

-- ------------------------------------------------------------
-- 7. Sample Submission (IN_REVIEW), Quality Check, Rule Proposal & Notification
-- ------------------------------------------------------------
INSERT INTO submission (id, tenant_id, key, kind, skill_name, target_scope_id, category_id, proposed_version, state, author_id, submitted_at) VALUES
    ('88888888-0000-4000-8000-000000000901', 'a1a1a1a1-0000-4000-8000-000000000001',
     'SUB-1001', 'NEW', 'kafka-outbox-pattern', '22222222-0000-4000-8000-000000000301',
     '33333333-0000-4000-8000-000000000401', '1.0.0', 'IN_REVIEW',
     'c3c3c3c3-0000-4000-8000-000000000002', now())
ON CONFLICT DO NOTHING;

INSERT INTO submission_file (tenant_id, submission_id, path, content, media_type, size_bytes) VALUES
    ('a1a1a1a1-0000-4000-8000-000000000001', '88888888-0000-4000-8000-000000000901', 'SKILL.md',
     E'---\nname: kafka-outbox-pattern\ndescription: "Transactional Outbox pattern with PostgreSQL and Kafka."\nlicense: MIT\n---\n\n# Transactional Outbox Pattern\n\n## Wann anwenden\nWenn Domain-Events atomar mit Datenbank-Änderungen publiziert werden müssen.\n\n## Regeln\n1. Outbox-Eintrag in derselben DB-Transaktion schreiben.\n2. Idempotenten Consumer anhand `event_id` sicherstellen.',
     'text/markdown', 332)
ON CONFLICT DO NOTHING;

INSERT INTO rule_proposal (id, tenant_id, source_system, source_id, payload_hash, target_team_id, target_category_id, title, description, content_markdown, suggested_slug, state) VALUES
    ('99999999-0000-4000-8000-000000000951', 'a1a1a1a1-0000-4000-8000-000000000001',
     'openwiki', 'OW-42', 'hash-ow-42',
     '11111111-0000-4000-8000-000000000201', '33333333-0000-4000-8000-000000000401',
     'Idempotency Keys für REST POST Endpunkte',
     'Vorschlag aus dem Architektur-Wiki für konsistente Idempotency-Header.',
     E'---\nname: rest-idempotency-keys\ndescription: "Idempotency-Key header standard for mutating POST endpoints."\n---\n\n# REST Idempotency-Key Standard\nMutierende POST-Endpunkte sollen den Header `Idempotency-Key` unterstützen.',
     'rest-idempotency-keys', 'OPEN')
ON CONFLICT DO NOTHING;

INSERT INTO notification (tenant_id, user_id, type, title, body, link) VALUES
    ('a1a1a1a1-0000-4000-8000-000000000001', 'c3c3c3c3-0000-4000-8000-000000000001',
     'SUBMISSION_READY', 'Neue Einreichung zur Prüfung: kafka-outbox-pattern',
     'Bob hat Version 1.0.0 von kafka-outbox-pattern eingereicht (SUB-1001).',
     '/admin/submissions/88888888-0000-4000-8000-000000000901')
ON CONFLICT DO NOTHING;

-- ------------------------------------------------------------
-- 8. Default AI Routes (Script Mode Safe Fallback + OpenAI/Anthropic ready)
-- ------------------------------------------------------------
INSERT INTO ai_route (tenant_id, purpose, provider, model, temperature, max_tokens, timeout_seconds) VALUES
    ('a1a1a1a1-0000-4000-8000-000000000001', 'DRAFT', 'script', 'script-draft', 0.2, 2048, 30),
    ('a1a1a1a1-0000-4000-8000-000000000001', 'REVIEW', 'script', 'script-review', 0.1, 2048, 30),
    ('a1a1a1a1-0000-4000-8000-000000000001', 'SEMVER', 'script', 'script-semver', 0.1, 512, 15),
    ('a1a1a1a1-0000-4000-8000-000000000001', 'EMBEDDING', 'script', 'script-embed', 0.0, 0, 15),
    ('a1a1a1a1-0000-4000-8000-000000000001', 'EVAL', 'script', 'script-eval', 0.2, 2048, 30),
    ('a1a1a1a1-0000-4000-8000-000000000001', 'CHAT', 'script', 'script-chat', 0.3, 2048, 30)
ON CONFLICT DO NOTHING;

SELECT setval('submission_seq', GREATEST(1002, (SELECT COALESCE(MAX(NULLIF(regexp_replace(key, '^SUB-', ''), '')::bigint), 1001) + 1 FROM submission WHERE key ~ '^SUB-[0-9]+$')), false);
