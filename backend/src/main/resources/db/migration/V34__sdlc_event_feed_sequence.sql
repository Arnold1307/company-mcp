ALTER TABLE sdlc_event ADD COLUMN seq BIGINT;

ALTER TABLE sdlc_event DISABLE TRIGGER trg_sdlc_event_no_update_delete;
WITH numbered_events AS (
    SELECT event_id,
           row_number() OVER (PARTITION BY tenant_id ORDER BY received_at, event_id) AS event_seq
    FROM sdlc_event
)
UPDATE sdlc_event
SET seq = numbered_events.event_seq
FROM numbered_events
WHERE sdlc_event.event_id = numbered_events.event_id;
ALTER TABLE sdlc_event ENABLE TRIGGER trg_sdlc_event_no_update_delete;

ALTER TABLE sdlc_event
    ALTER COLUMN seq SET NOT NULL,
    ADD CONSTRAINT uq_sdlc_event_tenant_seq UNIQUE (tenant_id, seq);

CREATE INDEX idx_sdlc_event_tenant_event_type_seq
    ON sdlc_event (tenant_id, event_type, seq);
