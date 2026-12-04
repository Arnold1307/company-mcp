package de.papplic.ccr.governance;

import de.papplic.ccr.common.NotFoundException;
import de.papplic.ccr.common.TenantTx;
import de.papplic.ccr.common.events.GovernanceEvents.SkillActivated;
import de.papplic.ccr.governance.GovernanceModels.SkillExecutionResultDto;
import de.papplic.ccr.iam.TprPrincipal;
import de.papplic.ccr.org.OrgModels.ScopeDto;
import de.papplic.ccr.org.OrgService;
import de.papplic.ccr.skillcatalog.SkillCatalogModels.SkillRef;
import de.papplic.ccr.skillcatalog.SkillCatalogModels.VersionRef;
import de.papplic.ccr.skillcatalog.SkillCatalogService;
import de.papplic.ccr.skillcatalog.SkillVersionService;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.*;

@Service
@RequiredArgsConstructor
public class SkillExecutionService {

    private final JdbcClient jdbc;
    private final TenantTx tenantTx;
    private final SkillCatalogService catalogService;
    private final SkillVersionService versionService;
    private final OrgService orgService;
    private final ApplicationEventPublisher events;
    private final Clock clock;
    private final JsonMapper jsonMapper = JsonMapper.builder().build();

    public SkillExecutionResultDto executeSkill(TprPrincipal principal, UUID skillId, String scopeKey, Map<String, Object> params) {
        long startNs = System.nanoTime();
        UUID tenantId = principal.tenantId();
        SkillRef skill = catalogService.getSkill(tenantId, skillId);
        ScopeDto scope = (scopeKey != null && !scopeKey.isBlank())
                ? orgService.getScopeByKey(tenantId, scopeKey)
                : orgService.getScope(tenantId, skill.scopeId());

        Optional<VersionRef> verOpt = versionService.latestPublished(tenantId, skillId, true);
        String version = verOpt.map(VersionRef::version).orElse("0.0.0");

        Map<String, Object> resultPayload = new LinkedHashMap<>();
        resultPayload.put("skillName", skill.name());
        resultPayload.put("version", version);
        resultPayload.put("scopeKey", scope.key());
        resultPayload.put("params", params != null ? params : Map.of());
        resultPayload.put("output", "Skill '" + skill.name() + "' (v" + version + ") erfolgreich ausgeführt.");

        String resultJson;
        try {
            resultJson = jsonMapper.writeValueAsString(resultPayload);
        } catch (Exception e) {
            resultJson = "{}";
        }

        int durationMs = (int) Math.max(1L, (System.nanoTime() - startNs) / 1_000_000L);
        UUID execId = UUID.randomUUID();
        Instant now = Instant.now(clock);

        final String finalResultJson = resultJson;
        tenantTx.runVoid(principal, () -> jdbc.sql("""
                insert into skill_execution (
                    id, tenant_id, skill_id, version, user_id, scope_id,
                    execution_type, result_status, result_data, execution_time_ms, created_at)
                values (?, ?, ?, ?, ?, ?, 'demo', 'success', cast(? as jsonb), ?, ?)""")
                .params(execId, tenantId, skillId, version, principal.userId(), scope.id(),
                        finalResultJson, durationMs, Timestamp.from(now))
                .update());

        List<UUID> teams = orgService.teamIdsOfUser(tenantId, principal.userId());
        UUID teamId = teams.isEmpty() ? null : teams.getFirst();
        catalogService.recordUsage(tenantId, skillId, version,
                LocalDate.now(clock.withZone(ZoneOffset.UTC)), teamId, 1, 0);

        events.publishEvent(new SkillActivated(
                tenantId, skillId, verOpt.map(VersionRef::id).orElse(null), version, teamId));

        return new SkillExecutionResultDto(execId, skillId, skill.name(), version, "success", finalResultJson, durationMs, now);
    }

    public SkillExecutionResultDto executeByName(TprPrincipal principal, String skillName, String scopeKey, Map<String, Object> params) {
        SkillRef skill = catalogService.resolveVisibleOrThrow(principal, skillName, scopeKey);
        return executeSkill(principal, skill.id(), scopeKey, params);
    }

    public List<SkillExecutionResultDto> getMyHistory(TprPrincipal principal, int limit) {
        return tenantTx.run(principal, () -> jdbc.sql("""
                select e.id, e.skill_id, s.name, e.version, e.result_status, e.result_data::text, e.execution_time_ms, e.created_at
                from skill_execution e
                join skill s on s.id = e.skill_id
                where e.user_id = ?
                order by e.created_at desc
                limit ?""")
                .params(principal.userId(), limit)
                .query((rs, i) -> new SkillExecutionResultDto(
                        rs.getObject(1, UUID.class),
                        rs.getObject(2, UUID.class),
                        rs.getString(3),
                        rs.getString(4),
                        rs.getString(5),
                        rs.getString(6),
                        rs.getObject(7) != null ? rs.getInt(7) : null,
                        rs.getTimestamp(8).toInstant()))
                .list());
    }

    public List<SkillExecutionResultDto> getSkillHistory(UUID tenantId, UUID skillId, int limit) {
        return tenantTx.run(tenantId, () -> jdbc.sql("""
                select e.id, e.skill_id, s.name, e.version, e.result_status, e.result_data::text, e.execution_time_ms, e.created_at
                from skill_execution e
                join skill s on s.id = e.skill_id
                where e.skill_id = ?
                order by e.created_at desc
                limit ?""")
                .params(skillId, limit)
                .query((rs, i) -> new SkillExecutionResultDto(
                        rs.getObject(1, UUID.class),
                        rs.getObject(2, UUID.class),
                        rs.getString(3),
                        rs.getString(4),
                        rs.getString(5),
                        rs.getString(6),
                        rs.getObject(7) != null ? rs.getInt(7) : null,
                        rs.getTimestamp(8).toInstant()))
                .list());
    }

    public long getExecutionCount(UUID tenantId, UUID skillId) {
        return tenantTx.run(tenantId, () -> jdbc.sql(
                "select count(*) from skill_execution where skill_id = ?")
                .param(skillId).query(Long.class).single());
    }
}
