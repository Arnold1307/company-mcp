-- ============================================================
-- V27: Tenant-scoped service tokens for X-Company-Mcp-Token.
--
-- Each token belongs to one tenant and is stored only as SHA-256 hash. The global
-- company-mcp.service-token keeps working for compatibility.
--
-- The token must be resolved before a tenant context exists, so the lookup goes through
-- tpr_resolve_service_token(), a SECURITY DEFINER function owned by the migration owner. It
-- returns only the tenant id of an active (not revoked) token and nothing else.
-- ============================================================

CREATE TABLE tpr_service_token (
    id          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id   UUID NOT NULL REFERENCES tenant(id),
    name        VARCHAR(120) NOT NULL,
    token_hash  CHAR(64) NOT NULL UNIQUE,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    revoked_at  TIMESTAMPTZ
);

ALTER TABLE tpr_service_token ENABLE ROW LEVEL SECURITY;
ALTER TABLE tpr_service_token FORCE ROW LEVEL SECURITY;

CREATE POLICY tenant_isolation ON tpr_service_token FOR ALL
    USING (tenant_id = NULLIF(current_setting('app.current_tenant_id', true), '')::uuid)
    WITH CHECK (tenant_id = NULLIF(current_setting('app.current_tenant_id', true), '')::uuid);

GRANT SELECT, INSERT, UPDATE ON tpr_service_token TO tpr_app;

CREATE FUNCTION tpr_resolve_service_token(p_hash text) RETURNS uuid
    LANGUAGE sql STABLE SECURITY DEFINER SET search_path = public
AS $$
    SELECT tenant_id FROM tpr_service_token WHERE token_hash = p_hash AND revoked_at IS NULL
$$;

REVOKE ALL ON FUNCTION tpr_resolve_service_token(text) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION tpr_resolve_service_token(text) TO tpr_app;
