CREATE TABLE sdlc_event_feed_consumer_state (
    consumer_id UUID PRIMARY KEY REFERENCES tpr_service_token(id) ON DELETE CASCADE,
    tenant_id UUID NOT NULL REFERENCES tenant(id),
    last_polled_at TIMESTAMPTZ,
    last_cursor BIGINT NOT NULL DEFAULT 0 CHECK (last_cursor >= 0)
);

CREATE INDEX idx_sdlc_event_feed_consumer_state_tenant
    ON sdlc_event_feed_consumer_state (tenant_id, consumer_id);

ALTER TABLE sdlc_event_feed_consumer_state ENABLE ROW LEVEL SECURITY;
ALTER TABLE sdlc_event_feed_consumer_state FORCE ROW LEVEL SECURITY;
CREATE POLICY tenant_isolation ON sdlc_event_feed_consumer_state
    FOR ALL
    USING (tenant_id = NULLIF(current_setting('app.current_tenant_id', true), '')::uuid)
    WITH CHECK (tenant_id = NULLIF(current_setting('app.current_tenant_id', true), '')::uuid);

GRANT SELECT, INSERT, UPDATE, DELETE ON sdlc_event_feed_consumer_state TO tpr_app;

INSERT INTO sdlc_event_feed_consumer_state (consumer_id, tenant_id)
SELECT id, tenant_id
FROM tpr_service_token
WHERE revoked_at IS NULL
  AND scopes && ARRAY['events.read', 'events.read.all']::text[];

CREATE FUNCTION tpr_event_feed_consumer_metrics()
RETURNS TABLE(consumer_id UUID, last_poll_timestamp_seconds DOUBLE PRECISION, backlog_events BIGINT)
    LANGUAGE sql STABLE SECURITY DEFINER SET search_path = public, pg_temp
AS $$
    SELECT state.consumer_id,
           COALESCE(EXTRACT(EPOCH FROM state.last_polled_at), 0)::DOUBLE PRECISION,
           GREATEST(
               COALESCE((
                   SELECT MAX(e.seq)
                   FROM sdlc_event e
                   WHERE e.tenant_id = state.tenant_id
               ), 0) - state.last_cursor,
               0
           )
    FROM sdlc_event_feed_consumer_state state
    JOIN tpr_service_token token
      ON token.id = state.consumer_id
     AND token.tenant_id = state.tenant_id
    WHERE token.revoked_at IS NULL
      AND token.scopes && ARRAY['events.read', 'events.read.all']::text[]
$$;

REVOKE ALL ON FUNCTION tpr_event_feed_consumer_metrics() FROM PUBLIC;
GRANT EXECUTE ON FUNCTION tpr_event_feed_consumer_metrics() TO tpr_app;
