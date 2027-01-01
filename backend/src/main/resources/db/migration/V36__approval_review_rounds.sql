-- Decisions count only for the content they were made on. Every new submit supersedes the decisions of the
-- previous review round; the rows stay for traceability.
ALTER TABLE approval ADD COLUMN superseded_at TIMESTAMPTZ;

-- Existing data: decisions made before the latest change request belong to an earlier round. Submissions that
-- reached APPROVED with the help of such decisions go back to review.
DO $$
DECLARE
    t UUID;
BEGIN
    FOR t IN SELECT id FROM tenant LOOP
        PERFORM set_config('app.current_tenant_id', t::text, true);

        UPDATE approval a
        SET superseded_at = now()
        WHERE a.tenant_id = t
          AND a.created_at < (SELECT max(c.created_at) FROM approval c
                              WHERE c.submission_id = a.submission_id AND c.decision = 'REQUEST_CHANGES');

        UPDATE submission s
        SET state = 'IN_REVIEW', version = s.version + 1
        WHERE s.tenant_id = t
          AND s.state = 'APPROVED'
          AND EXISTS (SELECT 1 FROM approval a
                      WHERE a.submission_id = s.id AND a.decision = 'APPROVE' AND a.superseded_at IS NOT NULL);
    END LOOP;
    PERFORM set_config('app.current_tenant_id', '', true);
END $$;
