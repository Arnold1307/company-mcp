-- WS-10: Betriebs-Rückkanal für incident.closed (Spec 10 A-1 bis A-6).
-- Speichert abgeschlossene Incidents idempotent je Mandant + Event/Incident,
-- ermittelt plausible Spec-Kandidaten aus dem Release-Nachweis ohne Auto-Zuordnung
-- und verknüpft den erzeugten OPEN-Regelvorschlag sowie Weiterleitungen an ai-learning/SpecLab.

CREATE TABLE tpr_incident_record (
    id                 UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id          UUID NOT NULL REFERENCES tenant(id) ON DELETE CASCADE,
    event_id           UUID NOT NULL,
    incident_id        VARCHAR(128) NOT NULL,
    severity           VARCHAR(32) NOT NULL,
    service_name       VARCHAR(128) NOT NULL,
    release_id         VARCHAR(128),
    summary            TEXT NOT NULL,
    ursache            TEXT NOT NULL,
    lehren_json        JSONB NOT NULL DEFAULT '[]'::jsonb,
    confirmed_spec_ref VARCHAR(255),
    confirmed_by       VARCHAR(255),
    confirmed_at       TIMESTAMPTZ,
    rule_proposal_id   UUID,
    ai_learning_status VARCHAR(32) NOT NULL DEFAULT 'SKIPPED',
    speclab_status     VARCHAR(32) NOT NULL DEFAULT 'SKIPPED',
    created_at         TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uq_tpr_incident_event UNIQUE (tenant_id, event_id),
    CONSTRAINT uq_tpr_incident_id UNIQUE (tenant_id, incident_id)
);

CREATE TABLE tpr_incident_spec_candidate (
    id                 UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id          UUID NOT NULL REFERENCES tenant(id) ON DELETE CASCADE,
    incident_record_id UUID NOT NULL REFERENCES tpr_incident_record(id) ON DELETE CASCADE,
    spec_ref           VARCHAR(255) NOT NULL,
    spec_version       INTEGER,
    source_release_id  VARCHAR(128),
    confidence         VARCHAR(32) NOT NULL DEFAULT 'CANDIDATE',
    created_at         TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uq_tpr_incident_spec_cand UNIQUE (incident_record_id, spec_ref)
);

CREATE INDEX idx_tpr_incident_record_tenant_created
    ON tpr_incident_record (tenant_id, created_at DESC);
CREATE INDEX idx_tpr_incident_spec_cand_record
    ON tpr_incident_spec_candidate (incident_record_id);

ALTER TABLE tpr_incident_record ENABLE ROW LEVEL SECURITY;
ALTER TABLE tpr_incident_record FORCE ROW LEVEL SECURITY;
CREATE POLICY tenant_isolation ON tpr_incident_record
    USING (tenant_id = NULLIF(current_setting('app.current_tenant_id', true), '')::uuid)
    WITH CHECK (tenant_id = NULLIF(current_setting('app.current_tenant_id', true), '')::uuid);

ALTER TABLE tpr_incident_spec_candidate ENABLE ROW LEVEL SECURITY;
ALTER TABLE tpr_incident_spec_candidate FORCE ROW LEVEL SECURITY;
CREATE POLICY tenant_isolation ON tpr_incident_spec_candidate
    USING (tenant_id = NULLIF(current_setting('app.current_tenant_id', true), '')::uuid)
    WITH CHECK (tenant_id = NULLIF(current_setting('app.current_tenant_id', true), '')::uuid);

GRANT SELECT, INSERT, UPDATE, DELETE ON tpr_incident_record TO tpr_app;
GRANT SELECT, INSERT, UPDATE, DELETE ON tpr_incident_spec_candidate TO tpr_app;
