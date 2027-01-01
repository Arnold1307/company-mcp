package de.papplic.ccr.personalskill;

import de.papplic.ccr.common.TenantTx;
import de.papplic.ccr.common.events.GovernanceEvents.SkillVersionPublished;
import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** Marks a personal skill as published once the submission made from it is released. */
@Component
@RequiredArgsConstructor
class PersonalSkillPublicationListener {

    private final JdbcClient jdbc;
    private final TenantTx tenantTx;

    @EventListener
    public void onVersionPublished(SkillVersionPublished e) {
        tenantTx.runVoid(e.tenantId(), () -> jdbc.sql("""
                        update personal_skill p
                        set published_category_id = c.id, published_category_name = c.label,
                            published_skill_slug = s.name, submission_id = null
                        from skill_version v
                        join skill s on s.id = v.skill_id
                        join skill_category c on c.id = s.category_id
                        where v.id = ? and p.submission_id = v.submission_id""")
                .param(e.versionId()).update());
    }
}
