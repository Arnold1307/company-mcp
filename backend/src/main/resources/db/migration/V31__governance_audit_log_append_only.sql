-- ============================================================
-- V31: governance_audit_log wird append-only.
--
-- Bisher durfte die Anwendungsrolle tpr_app Zeilen im Audit-Log
-- aendern und loeschen (Grant aus V24). Die SHA-256-Hash-Kette
-- erkennt solche Aenderungen, verhindert sie aber nicht.
--
-- Wie bei sdlc_event (V20): Rechte auf SELECT/INSERT beschraenken
-- und UPDATE/DELETE/TRUNCATE zusaetzlich per Trigger ablehnen. Der
-- Trigger gilt auch fuer Rollen mit Tabellenrechten, nicht aber fuer
-- Superuser mit session_replication_role = replica. Diesen Fall
-- deckt weiterhin die Hash-Kette ab.
--
-- tpr_app existiert garantiert (V5 legt die Rolle bei Bedarf an).
-- ============================================================

REVOKE UPDATE, DELETE, TRUNCATE ON governance_audit_log FROM tpr_app;
GRANT SELECT, INSERT ON governance_audit_log TO tpr_app;

CREATE FUNCTION governance_audit_log_reject_change() RETURNS trigger
    LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION 'governance_audit_log ist unveraenderlich (%)', TG_OP
        USING ERRCODE = 'insufficient_privilege';
END;
$$;

CREATE TRIGGER trg_governance_audit_log_no_update_delete
    BEFORE UPDATE OR DELETE ON governance_audit_log
    FOR EACH ROW EXECUTE FUNCTION governance_audit_log_reject_change();

CREATE TRIGGER trg_governance_audit_log_no_truncate
    BEFORE TRUNCATE ON governance_audit_log
    FOR EACH STATEMENT EXECUTE FUNCTION governance_audit_log_reject_change();
