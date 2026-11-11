-- WS-03 T1: Gateway alias registry and provider allowances per data class.
-- Alias × tenant × data_classification → approved model_id (+ optional fallback, timeout).

CREATE TABLE tpr_model_alias (
    tenant_id            UUID NOT NULL REFERENCES tenant(id),
    alias                VARCHAR(64) NOT NULL,
    data_classification  VARCHAR(16) NOT NULL,
    model_id             VARCHAR(120) NOT NULL,
    fallback_model_id    VARCHAR(120),
    timeout_ms           INTEGER NOT NULL DEFAULT 60000,
    PRIMARY KEY (tenant_id, alias, data_classification),
    CONSTRAINT chk_model_alias_lower CHECK (alias = lower(alias)),
    CONSTRAINT chk_model_alias_class CHECK (data_classification IN ('PUBLIC', 'INTERNAL', 'CONFIDENTIAL', 'RESTRICTED')),
    CONSTRAINT chk_model_alias_timeout CHECK (timeout_ms > 0),
    CONSTRAINT fk_model_alias_model
        FOREIGN KEY (tenant_id, model_id) REFERENCES tpr_model_approval (tenant_id, model_id)
);

CREATE TABLE tpr_provider_allowance (
    tenant_id            UUID NOT NULL REFERENCES tenant(id),
    data_classification  VARCHAR(16) NOT NULL,
    provider             VARCHAR(120) NOT NULL,
    PRIMARY KEY (tenant_id, data_classification, provider),
    CONSTRAINT chk_provider_allowance_class CHECK (data_classification IN ('PUBLIC', 'INTERNAL', 'CONFIDENTIAL', 'RESTRICTED'))
);

ALTER TABLE tpr_model_alias ENABLE ROW LEVEL SECURITY;
ALTER TABLE tpr_model_alias FORCE ROW LEVEL SECURITY;
CREATE POLICY tenant_isolation ON tpr_model_alias
    FOR ALL
    USING (tenant_id = NULLIF(current_setting('app.current_tenant_id', true), '')::uuid)
    WITH CHECK (tenant_id = NULLIF(current_setting('app.current_tenant_id', true), '')::uuid);

ALTER TABLE tpr_provider_allowance ENABLE ROW LEVEL SECURITY;
ALTER TABLE tpr_provider_allowance FORCE ROW LEVEL SECURITY;
CREATE POLICY tenant_isolation ON tpr_provider_allowance
    FOR ALL
    USING (tenant_id = NULLIF(current_setting('app.current_tenant_id', true), '')::uuid)
    WITH CHECK (tenant_id = NULLIF(current_setting('app.current_tenant_id', true), '')::uuid);

GRANT SELECT, INSERT, UPDATE, DELETE ON tpr_model_alias TO tpr_app;
GRANT SELECT, INSERT, UPDATE, DELETE ON tpr_provider_allowance TO tpr_app;

-- Demo tenant papplic
SELECT set_config('app.current_tenant_id', 'a1a1a1a1-0000-4000-8000-000000000001', true);

INSERT INTO tpr_provider_allowance (tenant_id, data_classification, provider) VALUES
 ('a1a1a1a1-0000-4000-8000-000000000001', 'PUBLIC', 'OpenAI'),
 ('a1a1a1a1-0000-4000-8000-000000000001', 'PUBLIC', 'Anthropic'),
 ('a1a1a1a1-0000-4000-8000-000000000001', 'PUBLIC', 'Ollama (Local)'),
 ('a1a1a1a1-0000-4000-8000-000000000001', 'INTERNAL', 'OpenAI'),
 ('a1a1a1a1-0000-4000-8000-000000000001', 'INTERNAL', 'Anthropic'),
 ('a1a1a1a1-0000-4000-8000-000000000001', 'INTERNAL', 'Ollama (Local)'),
 ('a1a1a1a1-0000-4000-8000-000000000001', 'CONFIDENTIAL', 'Azure OpenAI'),
 ('a1a1a1a1-0000-4000-8000-000000000001', 'CONFIDENTIAL', 'AWS Bedrock'),
 ('a1a1a1a1-0000-4000-8000-000000000001', 'CONFIDENTIAL', 'Ollama (Local)'),
 ('a1a1a1a1-0000-4000-8000-000000000001', 'CONFIDENTIAL', 'Local Cluster'),
 ('a1a1a1a1-0000-4000-8000-000000000001', 'RESTRICTED', 'Ollama (Local)'),
 ('a1a1a1a1-0000-4000-8000-000000000001', 'RESTRICTED', 'Local Cluster');

INSERT INTO tpr_model_alias (tenant_id, alias, data_classification, model_id, fallback_model_id, timeout_ms) VALUES
 ('a1a1a1a1-0000-4000-8000-000000000001', 'standard', 'PUBLIC', 'gpt-4o', NULL, 30000),
 ('a1a1a1a1-0000-4000-8000-000000000001', 'standard', 'INTERNAL', 'gpt-4o', NULL, 30000),
 ('a1a1a1a1-0000-4000-8000-000000000001', 'standard', 'CONFIDENTIAL', 'azure/gpt-4o', 'ollama/llama3', 60000),
 ('a1a1a1a1-0000-4000-8000-000000000001', 'standard', 'RESTRICTED', 'ollama/llama3', NULL, 60000),
 ('a1a1a1a1-0000-4000-8000-000000000001', 'gruendlich', 'INTERNAL', 'claude-3-5-sonnet', NULL, 90000),
 ('a1a1a1a1-0000-4000-8000-000000000001', 'gruendlich', 'CONFIDENTIAL', 'aws/claude-3-5-sonnet', 'ollama/llama3', 90000),
 ('a1a1a1a1-0000-4000-8000-000000000001', 'schnell', 'RESTRICTED', 'ollama/mistral', NULL, 20000),
 ('a1a1a1a1-0000-4000-8000-000000000001', 'test', 'PUBLIC', 'ollama/llama3', NULL, 5000),
 ('a1a1a1a1-0000-4000-8000-000000000001', 'test', 'INTERNAL', 'ollama/llama3', NULL, 5000),
 ('a1a1a1a1-0000-4000-8000-000000000001', 'test', 'CONFIDENTIAL', 'ollama/llama3', NULL, 5000),
 ('a1a1a1a1-0000-4000-8000-000000000001', 'test', 'RESTRICTED', 'ollama/llama3', NULL, 5000);
