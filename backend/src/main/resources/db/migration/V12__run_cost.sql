-- Kosten je Ticket oder Agentenlauf. Der Schlüssel kommt vom Client,
-- ein Modelllauf findet hier nicht statt. Mandantentrennung wie bei tpr_usage.

CREATE TABLE tpr_run_cost (
    id         UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id  UUID NOT NULL REFERENCES tenant(id),
    user_id    UUID NOT NULL REFERENCES app_user(id),
    lauf_ref   VARCHAR(80) NOT NULL,
    cost_eur   NUMERIC(12, 4) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX idx_run_cost_tenant_ref ON tpr_run_cost (tenant_id, lauf_ref, created_at);

ALTER TABLE tpr_run_cost ENABLE ROW LEVEL SECURITY;
ALTER TABLE tpr_run_cost FORCE ROW LEVEL SECURITY;
CREATE POLICY tenant_isolation ON tpr_run_cost
    FOR ALL
    USING (tenant_id = NULLIF(current_setting('app.current_tenant_id', true), '')::uuid)
    WITH CHECK (tenant_id = NULLIF(current_setting('app.current_tenant_id', true), '')::uuid);
