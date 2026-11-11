-- WS-03 T4: Gateway run-ledger fields on tpr_run_cost.
-- Existing client-reported cost rows stay valid (all new columns nullable / defaulted).
-- Prompt/response plaintext is never stored; only optional prompt_sha256.

ALTER TABLE tpr_run_cost ADD COLUMN alias VARCHAR(64);
ALTER TABLE tpr_run_cost ADD COLUMN trace_id VARCHAR(32);
ALTER TABLE tpr_run_cost ADD COLUMN spec_ref VARCHAR(256);
ALTER TABLE tpr_run_cost ADD COLUMN task_ref VARCHAR(256);
ALTER TABLE tpr_run_cost ADD COLUMN prompt_sha256 VARCHAR(64);
ALTER TABLE tpr_run_cost ADD COLUMN fallback_used BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE tpr_run_cost ADD COLUMN prompt_tokens INTEGER;
ALTER TABLE tpr_run_cost ADD COLUMN completion_tokens INTEGER;
ALTER TABLE tpr_run_cost ADD COLUMN duration_ms INTEGER;
ALTER TABLE tpr_run_cost ADD COLUMN status VARCHAR(32);
ALTER TABLE tpr_run_cost ADD COLUMN source_system VARCHAR(120);

ALTER TABLE tpr_run_cost ADD CONSTRAINT chk_run_cost_trace_id
    CHECK (trace_id IS NULL OR trace_id ~ '^[0-9a-f]{32}$');

ALTER TABLE tpr_run_cost ADD CONSTRAINT chk_run_cost_prompt_sha256
    CHECK (prompt_sha256 IS NULL OR prompt_sha256 ~ '^[a-f0-9]{64}$');

ALTER TABLE tpr_run_cost ADD CONSTRAINT chk_run_cost_gateway_status
    CHECK (status IS NULL OR status IN ('OK', 'PROVIDER_ERROR', 'DATA_CLASS_NOT_ALLOWED', 'UNKNOWN_ALIAS', 'ERROR'));

ALTER TABLE tpr_run_cost ADD CONSTRAINT chk_run_cost_tokens_nonneg
    CHECK (
        (prompt_tokens IS NULL OR prompt_tokens >= 0)
        AND (completion_tokens IS NULL OR completion_tokens >= 0)
        AND (duration_ms IS NULL OR duration_ms >= 0)
    );

CREATE INDEX idx_run_cost_tenant_trace ON tpr_run_cost (tenant_id, trace_id)
    WHERE trace_id IS NOT NULL;
CREATE INDEX idx_run_cost_tenant_spec ON tpr_run_cost (tenant_id, spec_ref)
    WHERE spec_ref IS NOT NULL;
CREATE INDEX idx_run_cost_tenant_alias ON tpr_run_cost (tenant_id, alias, created_at)
    WHERE alias IS NOT NULL;
