-- Vergleichslog (Modell und Skill gegen Datensatz). Nur Kennzahlen, kein Prompt, keine
-- Eingabe und keine Ausgabe. Mandantenspezifisch über RLS, wie das Modell-Register.

CREATE TABLE tpr_model_comparison (
    id                  UUID PRIMARY KEY,
    tenant_id           UUID NOT NULL REFERENCES tenant(id),
    model_id            VARCHAR(120) NOT NULL,
    model_version       VARCHAR(80),
    data_classification VARCHAR(16)  NOT NULL,
    dataset_version     VARCHAR(80)  NOT NULL,
    skill_hash          VARCHAR(64)  NOT NULL,
    quality_score       DOUBLE PRECISION NOT NULL,
    cost_eur            DOUBLE PRECISION NOT NULL,
    recorded_at         TIMESTAMPTZ  NOT NULL,
    CONSTRAINT chk_model_comparison_class CHECK (data_classification IN ('PUBLIC', 'INTERNAL', 'CONFIDENTIAL', 'RESTRICTED')),
    CONSTRAINT chk_model_comparison_hash CHECK (skill_hash ~ '^[a-f0-9]{64}$'),
    CONSTRAINT chk_model_comparison_quality CHECK (quality_score >= 0 AND quality_score <= 1),
    CONSTRAINT chk_model_comparison_cost CHECK (cost_eur >= 0)
);

CREATE INDEX idx_model_comparison_tenant_recorded ON tpr_model_comparison (tenant_id, recorded_at);

ALTER TABLE tpr_model_comparison ENABLE ROW LEVEL SECURITY;
ALTER TABLE tpr_model_comparison FORCE ROW LEVEL SECURITY;
CREATE POLICY tenant_isolation ON tpr_model_comparison
    FOR ALL
    USING (tenant_id = NULLIF(current_setting('app.current_tenant_id', true), '')::uuid)
    WITH CHECK (tenant_id = NULLIF(current_setting('app.current_tenant_id', true), '')::uuid);
