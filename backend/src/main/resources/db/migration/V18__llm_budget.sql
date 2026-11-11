-- WS-03 T5: Euro budget per tenant × project × calendar month.

CREATE TABLE tpr_llm_budget (
    tenant_id   UUID NOT NULL REFERENCES tenant(id),
    project_id  UUID NOT NULL REFERENCES project(id),
    year_month  CHAR(7) NOT NULL,
    limit_eur   NUMERIC(12, 4) NOT NULL,
    spent_eur   NUMERIC(12, 4) NOT NULL DEFAULT 0,
    updated_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (tenant_id, project_id, year_month),
    CONSTRAINT chk_llm_budget_year_month CHECK (year_month ~ '^[0-9]{4}-[0-9]{2}$'),
    CONSTRAINT chk_llm_budget_limit CHECK (limit_eur >= 0),
    CONSTRAINT chk_llm_budget_spent CHECK (spent_eur >= 0)
);

ALTER TABLE tpr_llm_budget ENABLE ROW LEVEL SECURITY;
ALTER TABLE tpr_llm_budget FORCE ROW LEVEL SECURITY;
CREATE POLICY tenant_isolation ON tpr_llm_budget
    FOR ALL
    USING (tenant_id = NULLIF(current_setting('app.current_tenant_id', true), '')::uuid)
    WITH CHECK (tenant_id = NULLIF(current_setting('app.current_tenant_id', true), '')::uuid);

GRANT SELECT, INSERT, UPDATE, DELETE ON tpr_llm_budget TO tpr_app;

CREATE INDEX idx_llm_budget_tenant_month ON tpr_llm_budget (tenant_id, year_month);
