-- ============================================================
-- V32: Alle Seed-Skills explizit als INTERNAL klassifizieren.
--
-- Ermoeglicht die fail-closed-Pruefung bei explizitem targetModel
-- in load_skill und getPrompt (fehlende Klassifikation gilt als
-- RESTRICTED), ohne dass Public-Cloud-Modelle fuer die 16
-- Seed-Skills aus V2 und V25 gesperrt werden.
-- ============================================================

SELECT set_config('app.current_tenant_id', 'a1a1a1a1-0000-4000-8000-000000000001', true);

-- 1. V2: 6 Text-/Prompt-Seed-Items in tpr_item_version
UPDATE tpr_item_version
SET content = E'---\nclassification: INTERNAL\n---\n' || content
WHERE id IN (
    '17171717-0000-4000-8000-000000000001',
    '17171717-0000-4000-8000-000000000004',
    '17171717-0000-4000-8000-000000000005',
    '17171717-0000-4000-8000-000000000006',
    '17171717-0000-4000-8000-000000000007',
    '17171717-0000-4000-8000-000000000008'
)
  AND content NOT ILIKE '%classification:%';

-- 2. V2: 3 JSON TOOL_DEFINITION Seed-Items in tpr_item_version (bleibt gueltiges JSON)
UPDATE tpr_item_version
SET content = regexp_replace(content, '^\{', '{"classification":"INTERNAL",')
WHERE id IN (
    '17171717-0000-4000-8000-000000000002',
    '17171717-0000-4000-8000-000000000003',
    '17171717-0000-4000-8000-000000000009'
)
  AND content NOT ILIKE '%"classification"%';

-- 3. V25: 5 Governed Skills (skill_version + skill_file)
--    trg_skill_version_guard verhindert Aenderungen an PUBLISHED-Versionen zur Laufzeit;
--    innerhalb dieser Migration fuer die 5 Seed-Zeilen voruebergehend pausiert.
ALTER TABLE skill_version DISABLE TRIGGER trg_skill_version_guard;

UPDATE skill_version
SET content_markdown = regexp_replace(content_markdown, E'\\n---\\n', E'\nclassification: INTERNAL\n---\n'),
    frontmatter = COALESCE(frontmatter, '{}'::jsonb) || '{"classification":"INTERNAL"}'::jsonb
WHERE id IN (
    '55555555-0000-4000-8000-000000000601',
    '55555555-0000-4000-8000-000000000602',
    '55555555-0000-4000-8000-000000000603',
    '55555555-0000-4000-8000-000000000604',
    '55555555-0000-4000-8000-000000000605'
)
  AND content_markdown NOT ILIKE '%classification:%';

ALTER TABLE skill_version ENABLE TRIGGER trg_skill_version_guard;

UPDATE skill_file
SET content = regexp_replace(content, E'\\n---\\n', E'\nclassification: INTERNAL\n---\n'),
    size_bytes = octet_length(regexp_replace(content, E'\\n---\\n', E'\nclassification: INTERNAL\n---\n'))
WHERE version_id IN (
    '55555555-0000-4000-8000-000000000601',
    '55555555-0000-4000-8000-000000000602',
    '55555555-0000-4000-8000-000000000603',
    '55555555-0000-4000-8000-000000000604',
    '55555555-0000-4000-8000-000000000605'
)
  AND path = 'SKILL.md'
  AND content NOT ILIKE '%classification:%';

-- 4. V25: 2 Personal Skills (personal_skill + personal_skill_version)
UPDATE personal_skill
SET content_markdown = regexp_replace(content_markdown, E'\\n---\\n', E'\nclassification: INTERNAL\n---\n')
WHERE id IN (
    '66666666-0000-4000-8000-000000000701',
    '66666666-0000-4000-8000-000000000702'
)
  AND content_markdown NOT ILIKE '%classification:%';

UPDATE personal_skill_version
SET content_markdown = regexp_replace(content_markdown, E'\\n---\\n', E'\nclassification: INTERNAL\n---\n')
WHERE personal_skill_id IN (
    '66666666-0000-4000-8000-000000000701',
    '66666666-0000-4000-8000-000000000702'
)
  AND version_number = 1
  AND content_markdown NOT ILIKE '%classification:%';

-- 5. V25: Beispiel-Einreichung und Regelvorschlag konsistent halten
UPDATE submission_file
SET content = regexp_replace(content, E'\\n---\\n', E'\nclassification: INTERNAL\n---\n'),
    size_bytes = octet_length(regexp_replace(content, E'\\n---\\n', E'\nclassification: INTERNAL\n---\n'))
WHERE submission_id = '88888888-0000-4000-8000-000000000901'
  AND path = 'SKILL.md'
  AND content NOT ILIKE '%classification:%';

UPDATE rule_proposal
SET content_markdown = regexp_replace(content_markdown, E'\\n---\\n', E'\nclassification: INTERNAL\n---\n')
WHERE id = '99999999-0000-4000-8000-000000000951'
  AND content_markdown NOT ILIKE '%classification:%';
