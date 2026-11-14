-- WS-23 T2: support the tenant/source/event/time window used by the review-event exporter.
CREATE INDEX idx_sdlc_event_tenant_source_type_time
    ON sdlc_event (tenant_id, source_system, event_type, occurred_at);
