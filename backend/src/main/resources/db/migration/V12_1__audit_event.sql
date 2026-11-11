CREATE TABLE audit_event (
    id          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id   UUID NOT NULL REFERENCES tenant(id),
    actor_id    UUID NOT NULL REFERENCES app_user(id),
    action      VARCHAR(40) NOT NULL,
    target_type VARCHAR(24) NOT NULL,
    target_id   UUID NOT NULL,
    details     JSONB NOT NULL DEFAULT '{}'::jsonb,
    occurred_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX idx_audit_event_tenant_at ON audit_event (tenant_id, occurred_at DESC);
CREATE INDEX idx_audit_event_tenant_target ON audit_event (tenant_id, target_id, occurred_at DESC);

ALTER TABLE audit_event ENABLE ROW LEVEL SECURITY;
ALTER TABLE audit_event FORCE ROW LEVEL SECURITY;
CREATE POLICY tenant_isolation ON audit_event
    USING (tenant_id = NULLIF(current_setting('app.current_tenant_id', true), '')::uuid)
    WITH CHECK (tenant_id = NULLIF(current_setting('app.current_tenant_id', true), '')::uuid);

GRANT SELECT, INSERT, UPDATE, DELETE ON audit_event TO tpr_app;
