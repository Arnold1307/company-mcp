-- WS-06 T2: Ereignisspeicher für sdlc-event/v1 (Spec A-1).
-- Unveränderlich: der Anwendungsrolle fehlen UPDATE/DELETE, zusätzlich verhindert ein Trigger jede Änderung.
-- Idempotenz über event_id (Primärschlüssel). content_sha256 ist die Summe des kanonischen Umschlags,
-- damit ein wiederholtes Ereignis (duplicate) von einem abweichenden Ereignis mit gleicher event_id (conflict) unterscheidbar ist.
-- task_ref wird aus payload.task_ref übernommen, sofern vorhanden (der Umschlag selbst kennt kein task_ref).

CREATE TABLE sdlc_event (
    event_id        UUID PRIMARY KEY,
    tenant_id       UUID NOT NULL REFERENCES tenant(id),
    event_type      VARCHAR(120) NOT NULL,
    occurred_at     TIMESTAMPTZ NOT NULL,
    received_at     TIMESTAMPTZ NOT NULL,
    trace_id        VARCHAR(32) NOT NULL,
    source_system   VARCHAR(120) NOT NULL,
    source_instance VARCHAR(200) NOT NULL,
    spec_ref        VARCHAR(256),
    spec_version    INTEGER,
    spec_checksum   VARCHAR(71),
    task_ref        VARCHAR(256),
    content_sha256  VARCHAR(71) NOT NULL,
    envelope        JSONB NOT NULL,
    CONSTRAINT chk_sdlc_event_trace_id CHECK (trace_id ~ '^[0-9a-f]{32}$'),
    CONSTRAINT chk_sdlc_event_content CHECK (content_sha256 ~ '^sha256:[0-9a-f]{64}$'),
    CONSTRAINT chk_sdlc_event_checksum CHECK (spec_checksum IS NULL OR spec_checksum ~ '^sha256:[0-9a-f]{64}$'),
    CONSTRAINT chk_sdlc_event_spec_complete CHECK (
        (spec_ref IS NULL AND spec_version IS NULL AND spec_checksum IS NULL)
        OR (spec_ref IS NOT NULL AND spec_version IS NOT NULL AND spec_checksum IS NOT NULL)
    ),
    CONSTRAINT chk_sdlc_event_spec_version CHECK (spec_version IS NULL OR spec_version >= 1)
);

CREATE INDEX idx_sdlc_event_tenant_spec ON sdlc_event (tenant_id, spec_ref) WHERE spec_ref IS NOT NULL;
CREATE INDEX idx_sdlc_event_tenant_task ON sdlc_event (tenant_id, task_ref) WHERE task_ref IS NOT NULL;
CREATE INDEX idx_sdlc_event_tenant_trace ON sdlc_event (tenant_id, trace_id);

ALTER TABLE sdlc_event ENABLE ROW LEVEL SECURITY;
ALTER TABLE sdlc_event FORCE ROW LEVEL SECURITY;
CREATE POLICY tenant_isolation ON sdlc_event
    USING (tenant_id = NULLIF(current_setting('app.current_tenant_id', true), '')::uuid)
    WITH CHECK (tenant_id = NULLIF(current_setting('app.current_tenant_id', true), '')::uuid);

GRANT SELECT, INSERT ON sdlc_event TO tpr_app;

CREATE FUNCTION sdlc_event_reject_change() RETURNS trigger
    LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION 'sdlc_event ist unveraenderlich (%)', TG_OP
        USING ERRCODE = 'insufficient_privilege';
END;
$$;

CREATE TRIGGER trg_sdlc_event_no_update_delete
    BEFORE UPDATE OR DELETE ON sdlc_event
    FOR EACH ROW EXECUTE FUNCTION sdlc_event_reject_change();

CREATE TRIGGER trg_sdlc_event_no_truncate
    BEFORE TRUNCATE ON sdlc_event
    FOR EACH STATEMENT EXECUTE FUNCTION sdlc_event_reject_change();
