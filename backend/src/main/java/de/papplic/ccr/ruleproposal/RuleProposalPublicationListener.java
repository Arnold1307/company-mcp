package de.papplic.ccr.ruleproposal;

import de.papplic.ccr.common.TenantTx;
import de.papplic.ccr.common.events.GovernanceEvents.SkillVersionPublished;
import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** Links an accepted rule proposal to the skill once the submission made from it is released. */
@Component
@RequiredArgsConstructor
class RuleProposalPublicationListener {

    private final JdbcClient jdbc;
    private final TenantTx tenantTx;

    @EventListener
    public void onVersionPublished(SkillVersionPublished e) {
        tenantTx.runVoid(e.tenantId(), () -> jdbc.sql("""
                        update rule_proposal rp
                        set accepted_skill_id = v.skill_id, version = rp.version + 1
                        from skill_version v
                        where v.id = ? and rp.accepted_submission_id = v.submission_id""")
                .param(e.versionId()).update());
    }
}
