-- Lauf-Protokoll: Jeder gemeldete Agentenlauf verweist auf die Skill-Version (SHA-256),
-- das verwendete Modell und die Datenklasse. Alle Spalten sind optional, damit reine
-- Kostenmeldungen (V12) weiter gültig bleiben.

ALTER TABLE tpr_run_cost ADD COLUMN skill_hash VARCHAR(64);
ALTER TABLE tpr_run_cost ADD COLUMN model_id VARCHAR(120);
ALTER TABLE tpr_run_cost ADD COLUMN data_classification VARCHAR(16);

ALTER TABLE tpr_run_cost ADD CONSTRAINT chk_run_cost_skill_hash
    CHECK (skill_hash IS NULL OR skill_hash ~ '^[a-f0-9]{64}$');

ALTER TABLE tpr_run_cost ADD CONSTRAINT chk_run_cost_classification
    CHECK (data_classification IS NULL OR data_classification IN ('PUBLIC', 'INTERNAL', 'CONFIDENTIAL', 'RESTRICTED'));

-- Ein Modell ohne Datenklasse ist nicht prüfbar.
ALTER TABLE tpr_run_cost ADD CONSTRAINT chk_run_cost_model_needs_class
    CHECK (model_id IS NULL OR data_classification IS NOT NULL);

CREATE INDEX idx_run_cost_tenant_created ON tpr_run_cost (tenant_id, created_at);
