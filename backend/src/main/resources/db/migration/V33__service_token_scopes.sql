ALTER TABLE tpr_service_token
    ADD COLUMN scopes TEXT[] NOT NULL DEFAULT ARRAY[]::text[],
    ADD CONSTRAINT chk_tpr_service_token_scopes
        CHECK (scopes <@ ARRAY['events.read', 'events.read.all']::text[]);

CREATE FUNCTION tpr_resolve_service_token_details(p_hash text)
RETURNS TABLE(token_id uuid, tenant_id uuid, token_name varchar(120), scopes text[])
    LANGUAGE sql STABLE SECURITY DEFINER SET search_path = public
AS $$
    SELECT id, tpr_service_token.tenant_id, name, tpr_service_token.scopes
    FROM tpr_service_token
    WHERE token_hash = p_hash AND revoked_at IS NULL
$$;

REVOKE ALL ON FUNCTION tpr_resolve_service_token_details(text) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION tpr_resolve_service_token_details(text) TO tpr_app;
