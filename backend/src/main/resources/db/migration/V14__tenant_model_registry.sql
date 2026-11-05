-- Mandantenspezifisches Modell-Register. Ein Modell ist nur freigegeben, wenn es für
-- den Mandanten hier steht, aktiv ist und die angefragte Datenklasse abdeckt.
-- Fehlt ein Eintrag, gilt das Modell als nicht freigegeben (fail-closed).

CREATE TABLE tpr_model_approval (
    tenant_id          UUID NOT NULL REFERENCES tenant(id),
    model_id           VARCHAR(120) NOT NULL,
    display_name       VARCHAR(200) NOT NULL,
    provider           VARCHAR(120) NOT NULL,
    max_classification VARCHAR(16)  NOT NULL,
    hosting_type       VARCHAR(40)  NOT NULL,
    description        VARCHAR(1000) NOT NULL DEFAULT '',
    active             BOOLEAN NOT NULL DEFAULT TRUE,
    updated_at         TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (tenant_id, model_id),
    CONSTRAINT chk_model_approval_id_lower CHECK (model_id = lower(model_id)),
    CONSTRAINT chk_model_approval_class CHECK (max_classification IN ('PUBLIC', 'INTERNAL', 'CONFIDENTIAL', 'RESTRICTED'))
);

ALTER TABLE tpr_model_approval ENABLE ROW LEVEL SECURITY;
ALTER TABLE tpr_model_approval FORCE ROW LEVEL SECURITY;
CREATE POLICY tenant_isolation ON tpr_model_approval
    FOR ALL
    USING (tenant_id = NULLIF(current_setting('app.current_tenant_id', true), '')::uuid)
    WITH CHECK (tenant_id = NULLIF(current_setting('app.current_tenant_id', true), '')::uuid);

-- Startbestand für den Demo-Mandanten "papplic" (bisher fest im Code). FORCE RLS gilt auch
-- für den Migrations-Owner, deshalb setzen wir den Mandantenkontext vor dem Insert.
SELECT set_config('app.current_tenant_id', 'a1a1a1a1-0000-4000-8000-000000000001', true);
INSERT INTO tpr_model_approval (tenant_id, model_id, display_name, provider, max_classification, hosting_type, description, active) VALUES
 ('a1a1a1a1-0000-4000-8000-000000000001', 'ollama/llama3', 'Ollama Llama 3', 'Ollama (Local)', 'RESTRICTED', 'ON_PREMISE_LOCAL',
  'Lokales On-Premise LLM ohne externen Datenabfluss, zugelassen bis RESTRICTED.', TRUE),
 ('a1a1a1a1-0000-4000-8000-000000000001', 'deepseek-r1-local', 'DeepSeek R1 (Local)', 'Local Cluster', 'RESTRICTED', 'ON_PREMISE_LOCAL',
  'Lokales Reasoning-Modell auf internem GPU-Cluster für streng vertrauliche Code- und Architekturanalysen.', TRUE),
 ('a1a1a1a1-0000-4000-8000-000000000001', 'ollama/mistral', 'Mistral 7B (Local)', 'Ollama (Local)', 'RESTRICTED', 'ON_PREMISE_LOCAL',
  'Lokales Open-Source-Modell für On-Premise Ausführung.', TRUE),
 ('a1a1a1a1-0000-4000-8000-000000000001', 'azure/gpt-4o', 'GPT-4o (Azure Enterprise)', 'Azure OpenAI', 'CONFIDENTIAL', 'ENTERPRISE_CLOUD',
  'Azure OpenAI Instanz mit Zero-Data-Retention und EU Data Boundary, freigegeben bis CONFIDENTIAL.', TRUE),
 ('a1a1a1a1-0000-4000-8000-000000000001', 'aws/claude-3-5-sonnet', 'Claude 3.5 Sonnet (AWS Bedrock EU)', 'AWS Bedrock', 'CONFIDENTIAL', 'ENTERPRISE_CLOUD',
  'AWS Bedrock in Region Frankfurt mit DPA und Verschlüsselung, freigegeben bis CONFIDENTIAL.', TRUE),
 ('a1a1a1a1-0000-4000-8000-000000000001', 'gpt-4o', 'GPT-4o (Public API)', 'OpenAI', 'INTERNAL', 'PUBLIC_CLOUD',
  'Direkte OpenAI Cloud API, nur für PUBLIC und unkritische INTERNAL Daten freigegeben.', TRUE),
 ('a1a1a1a1-0000-4000-8000-000000000001', 'claude-3-5-sonnet', 'Claude 3.5 Sonnet (Public API)', 'Anthropic', 'INTERNAL', 'PUBLIC_CLOUD',
  'Anthropic Cloud API, nur für PUBLIC und INTERNAL Daten freigegeben.', TRUE);
