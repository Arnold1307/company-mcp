-- WS-11: Automatische Regressionsläufe für Modell-Wechsel (model.changed) und Skill-Freigaben (skill.publish_requested).
-- Spec 11 A-4 / A-5: max. Drop 3 Prozentpunkte (0.03), Kostenlimit 20 EUR pro Regressionslauf,
-- manueller Override durch Kurator / Plattform-Admin mit Pflichtbegründung.

CREATE TABLE tpr_regression_run (
    id                 UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id          UUID NOT NULL REFERENCES tenant(id),
    trigger_event_id   UUID NOT NULL,
    trigger_event_type VARCHAR(64) NOT NULL,
    target_ref         VARCHAR(256) NOT NULL,
    status             VARCHAR(32) NOT NULL,
    baseline_pass_rate DOUBLE PRECISION NOT NULL,
    candidate_pass_rate DOUBLE PRECISION NOT NULL,
    drop_delta         DOUBLE PRECISION NOT NULL,
    max_drop_threshold DOUBLE PRECISION NOT NULL DEFAULT 0.03,
    estimated_cost_eur NUMERIC(10, 4) NOT NULL,
    cost_limit_eur     NUMERIC(10, 4) NOT NULL DEFAULT 20.0000,
    override_reason    TEXT,
    overridden_by      UUID REFERENCES app_user(id),
    overridden_at      TIMESTAMPTZ,
    created_at         TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uq_tpr_regression_trigger UNIQUE (tenant_id, trigger_event_id),
    CONSTRAINT chk_tpr_regression_status CHECK (status IN ('PASSED', 'FAILED_DROP', 'FAILED_COST_LIMIT', 'OVERRIDDEN')),
    CONSTRAINT chk_tpr_regression_trigger_type CHECK (trigger_event_type IN ('model.changed', 'skill.publish_requested', 'manual'))
);

CREATE INDEX idx_tpr_regression_run_tenant_created
    ON tpr_regression_run (tenant_id, created_at DESC);

ALTER TABLE tpr_regression_run ENABLE ROW LEVEL SECURITY;
ALTER TABLE tpr_regression_run FORCE ROW LEVEL SECURITY;
CREATE POLICY tenant_isolation ON tpr_regression_run
    USING (tenant_id = NULLIF(current_setting('app.current_tenant_id', true), '')::uuid)
    WITH CHECK (tenant_id = NULLIF(current_setting('app.current_tenant_id', true), '')::uuid);

GRANT SELECT, INSERT, UPDATE ON tpr_regression_run TO tpr_app;
