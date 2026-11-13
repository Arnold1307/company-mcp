-- WS-06 T7: Nachweis-Revisionen (Spec A-5).
-- Ein erzeugter Nachweis wird nie überschrieben: jeder Bau ist eine neue Zeile mit revision = letzte + 1.
-- previous_hash verweist auf den Hash der vorigen Revision desselben Release (Revision 1: NULL).
-- Unveränderlich wie sdlc_event (V20): der Anwendungsrolle fehlen UPDATE/DELETE/TRUNCATE, ein Trigger blockt zusätzlich.
-- document ist der Nachweis nach sdlc-evidence/v1 inklusive integrity.hash. JSONB normalisiert die Schlüsselreihenfolge;
-- die Hash-Prüfung arbeitet auf der kanonischen (sortierten) Form und bleibt dadurch reproduzierbar.

CREATE TABLE evidence_revision (
    id            UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id     UUID NOT NULL REFERENCES tenant(id),
    release_id    VARCHAR(256) NOT NULL,
    revision      INTEGER NOT NULL,
    built_at      TIMESTAMPTZ NOT NULL,
    document      JSONB NOT NULL,
    hash          VARCHAR(71) NOT NULL,
    previous_hash VARCHAR(71),
    CONSTRAINT uq_evidence_revision UNIQUE (tenant_id, release_id, revision),
    CONSTRAINT chk_evidence_revision_number CHECK (revision >= 1),
    CONSTRAINT chk_evidence_revision_hash CHECK (hash ~ '^sha256:[0-9a-f]{64}$'),
    CONSTRAINT chk_evidence_revision_previous CHECK (previous_hash IS NULL OR previous_hash ~ '^sha256:[0-9a-f]{64}$'),
    CONSTRAINT chk_evidence_revision_chain CHECK ((revision = 1) = (previous_hash IS NULL))
);

ALTER TABLE evidence_revision ENABLE ROW LEVEL SECURITY;
ALTER TABLE evidence_revision FORCE ROW LEVEL SECURITY;
CREATE POLICY tenant_isolation ON evidence_revision
    USING (tenant_id = NULLIF(current_setting('app.current_tenant_id', true), '')::uuid)
    WITH CHECK (tenant_id = NULLIF(current_setting('app.current_tenant_id', true), '')::uuid);

GRANT SELECT, INSERT ON evidence_revision TO tpr_app;
REVOKE UPDATE, DELETE, TRUNCATE ON evidence_revision FROM tpr_app;

CREATE FUNCTION evidence_revision_reject_change() RETURNS trigger
    LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION 'evidence_revision ist unveraenderlich (%)', TG_OP
        USING ERRCODE = 'insufficient_privilege';
END;
$$;

CREATE TRIGGER trg_evidence_revision_no_update_delete
    BEFORE UPDATE OR DELETE ON evidence_revision
    FOR EACH ROW EXECUTE FUNCTION evidence_revision_reject_change();

CREATE TRIGGER trg_evidence_revision_no_truncate
    BEFORE TRUNCATE ON evidence_revision
    FOR EACH STATEMENT EXECUTE FUNCTION evidence_revision_reject_change();
