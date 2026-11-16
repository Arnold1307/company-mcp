package de.papplic.ccr.governance;

import de.papplic.ccr.common.TenantTx;
import de.papplic.ccr.governance.GovernanceModels.HubMetricsDto;
import de.papplic.ccr.governance.GovernanceModels.SkillRecommendationDto;
import de.papplic.ccr.iam.TprPrincipal;
import de.papplic.ccr.org.OrgService;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class InsightsService {

    private final JdbcClient jdbc;
    private final TenantTx tenantTx;
    private final OrgService orgService;
    private final Clock clock;

    public HubMetricsDto metrics(UUID tenantId) {
        return tenantTx.run(tenantId, () -> {
            int totalSkills = jdbc.sql("select count(*) from skill where status <> 'ARCHIVED'")
                    .query(Integer.class).single();
            Instant sevenDaysAgo = Instant.now(clock).minusSeconds(7L * 86400L);
            int wau = jdbc.sql("""
                    select count(distinct user_id) from skill_execution
                    where created_at >= ?""")
                    .param(java.sql.Timestamp.from(sevenDaysAgo)).query(Integer.class).single();
            if (wau == 0) {
                LocalDate since = LocalDate.now(clock.withZone(ZoneOffset.UTC)).minusDays(7);
                wau = jdbc.sql("""
                        select count(distinct team_id) from skill_usage_daily
                        where day >= ? and activations > 0""")
                        .param(since).query(Integer.class).single();
            }
            int installs = jdbc.sql("select count(*) from installation").query(Integer.class).single();
            int inReview = jdbc.sql("select count(*) from submission where state in ('CHECKING', 'IN_REVIEW', 'APPROVED')")
                    .query(Integer.class).single();
            return new HubMetricsDto(totalSkills, wau, installs, inReview);
        });
    }

    public List<SkillRecommendationDto> recommendations(TprPrincipal principal, int limit) {
        UUID tenantId = principal.tenantId();
        return tenantTx.run(principal, () -> {
            Set<UUID> visible = orgService.visibleScopeIds(tenantId, principal.userId());
            if (visible.isEmpty()) return List.of();
            return jdbc.sql("""
                    select s.id, s.name, cat.label, s.rating_avg,
                           coalesce((select sum(u.activations) from skill_usage_daily u where u.skill_id = s.id), 0) as exec_count
                    from skill s
                    join skill_category cat on cat.id = s.category_id
                    where s.status = 'ACTIVE' and s.scope_id = any(cast(:scopes as uuid[]))
                    order by (s.rating_avg * 20.0 + least(coalesce((select sum(u.activations) from skill_usage_daily u where u.skill_id = s.id), 0), 500) * 0.1 + s.quality_score * 0.3) desc,
                             s.name asc
                    limit :lim""")
                    .param("scopes", visible.toArray(UUID[]::new))
                    .param("lim", limit)
                    .query((rs, i) -> {
                        double rating = rs.getDouble(4);
                        long execCount = rs.getLong(5);
                        double score = Math.round((rating * 20.0 + Math.min(execCount, 500) * 0.1) * 10.0) / 10.0;
                        return new SkillRecommendationDto(
                                rs.getObject(1, UUID.class),
                                rs.getString(2),
                                rs.getString(3),
                                rating,
                                execCount,
                                score);
                    })
                    .list();
        });
    }
}
