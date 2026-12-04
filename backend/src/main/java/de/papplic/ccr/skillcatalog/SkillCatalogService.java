package de.papplic.ccr.skillcatalog;

import de.papplic.ccr.common.BadInputException;
import de.papplic.ccr.common.NotFoundException;
import de.papplic.ccr.common.RuleViolationException;
import de.papplic.ccr.common.SemVer;
import de.papplic.ccr.common.SkillEnums.SkillStatus;
import de.papplic.ccr.common.SkillName;
import de.papplic.ccr.common.TenantTx;
import de.papplic.ccr.iam.TprPrincipal;
import de.papplic.ccr.org.OrgService;
import de.papplic.ccr.skillcatalog.SkillCatalogModels.*;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

import java.sql.Array;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.*;

@Service
@RequiredArgsConstructor
public class SkillCatalogService {

    private static final UUID NO_TEAM = new UUID(0L, 0L);

    private final JdbcClient jdbc;
    private final TenantTx tenantTx;
    private final OrgService orgService;
    private final Clock clock;

    // -------------------------------------------------------------------------
    // Core Lookups & Resolution (used by Detail, Search, Governance & RuleProposals)
    // -------------------------------------------------------------------------

    public SkillRef getSkill(UUID tenantId, UUID skillId) {
        return tenantTx.run(tenantId, () -> findSkillInTx(skillId)
                .orElseThrow(() -> new NotFoundException("Diesen Skill gibt es nicht.")));
    }

    public Optional<SkillRef> findSkill(UUID tenantId, String name, UUID scopeId) {
        return tenantTx.run(tenantId, () -> jdbc.sql(SKILL_SELECT + SKILL_FROM + " where s.name = ? and s.scope_id = ?")
                .params(name, scopeId).query(this::mapSkillRef).optional());
    }

    public List<SkillRef> skillsByName(UUID tenantId, String name) {
        return tenantTx.run(tenantId, () -> jdbc.sql(SKILL_SELECT + SKILL_FROM + " where s.name = ?")
                .param(name).query(this::mapSkillRef).list());
    }

    public Optional<SkillRef> resolveVisible(UUID tenantId, UUID userId, String name, UUID preferredScopeId) {
        Set<UUID> visible = orgService.visibleScopeIds(tenantId, userId);
        List<SkillRef> candidates = skillsByName(tenantId, name).stream()
                .filter(s -> visible.contains(s.scopeId()))
                .toList();
        Optional<SkillRef> company = candidates.stream().filter(s -> "COMPANY".equals(s.scopeLevel())).findFirst();
        if (company.isPresent() && company.get().locked()) return company;
        Optional<SkillRef> personal = candidates.stream().filter(s -> "PERSONAL".equals(s.scopeLevel())).findFirst();
        if (personal.isPresent()) return personal;
        Optional<SkillRef> project = candidates.stream()
                .filter(s -> "PROJECT".equals(s.scopeLevel()))
                .sorted(Comparator.comparing((SkillRef s) -> !s.scopeId().equals(preferredScopeId))
                        .thenComparing(SkillRef::scopeKey))
                .findFirst();
        return project.isPresent() ? project : company;
    }

    public SkillRef resolveVisibleOrThrow(TprPrincipal principal, String name, String scopeKey) {
        UUID preferred = resolveScopeIdByKey(principal.tenantId(), scopeKey);
        return resolveVisible(principal.tenantId(), principal.userId(), name, preferred)
                .orElseThrow(() -> new NotFoundException("Diesen Skill gibt es nicht oder er ist für dich nicht sichtbar."));
    }

    public List<UUID> watchers(UUID tenantId, UUID skillId) {
        return tenantTx.run(tenantId, () -> jdbc.sql("select user_id from skill_watch where skill_id = ?")
                .param(skillId).query(UUID.class).list());
    }

    // -------------------------------------------------------------------------
    // Skill Detail, Usage & Governance Mutations
    // -------------------------------------------------------------------------

    public SkillDetailDto detail(TprPrincipal principal, String name, String scopeKey, String versionParam) {
        UUID tenantId = principal.tenantId();
        UUID userId = principal.userId();
        SkillRef skill = resolveVisibleOrThrow(principal, name, scopeKey);
        return tenantTx.run(principal, () -> {
            List<VersionRef> versions = jdbc.sql(SkillVersionService.VERSION_SELECT + " where v.skill_id = ?")
                    .param(skill.id()).query(SkillVersionService::mapVersionRef).list().stream()
                    .sorted(Comparator.comparing((VersionRef v) -> safeSemVer(v.version())).reversed()
                            .thenComparing(VersionRef::versionNumber, Comparator.reverseOrder()))
                    .toList();

            VersionRef current;
            if (versionParam != null && !versionParam.isBlank()) {
                SemVer parsed = parseSemVerForNotFound(versionParam);
                current = versions.stream()
                        .filter(v -> safeSemVer(v.version()).equals(parsed))
                        .findFirst()
                        .orElseThrow(() -> new NotFoundException("Diese Version gibt es nicht."));
            } else {
                current = versions.stream()
                        .filter(v -> "PUBLISHED".equals(v.state()) && "STABLE".equals(v.channel()))
                        .findFirst()
                        .or(() -> versions.stream().filter(v -> "PUBLISHED".equals(v.state())).findFirst())
                        .orElse(versions.isEmpty() ? null : versions.getFirst());
            }

            List<FileContentDto> files = current == null ? List.of() : jdbc.sql("""
                            select path, media_type, content from skill_file
                            where version_id = ?
                            order by case when path = 'SKILL.md' then 0 else 1 end, path""")
                    .param(current.id())
                    .query((rs, i) -> new FileContentDto(rs.getString(1), rs.getString(2), rs.getString(3)))
                    .list();

            String teamName = skill.ownerTeamId() == null ? null : teamNamesInTx().get(skill.ownerTeamId());
            long likeCount = jdbc.sql("select count(*) from skill_like where skill_id = ?")
                    .param(skill.id()).query(Long.class).single();
            boolean likedByMe = jdbc.sql("select count(*) from skill_like where skill_id = ? and user_id = ?")
                    .params(skill.id(), userId).query(Integer.class).single() > 0;
            boolean watchedByMe = jdbc.sql("select count(*) from skill_watch where skill_id = ? and user_id = ?")
                    .params(skill.id(), userId).query(Integer.class).single() > 0;

            List<VersionSummaryDto> versionDtos = versions.stream().map(SkillCatalogService::toVersionSummary).toList();
            return new SkillDetailDto(
                    skill.id(),
                    skill.name(),
                    current != null ? current.title() : skill.name(),
                    current != null ? current.description() : "",
                    current != null ? current.contentMarkdown() : "",
                    skill.categoryKey(),
                    skill.categoryLabel(),
                    skill.categoryId(),
                    skill.scopeId(),
                    skill.scopeLevel(),
                    skill.scopeKey(),
                    skill.scopeName(),
                    skill.ownerTeamId(),
                    teamName,
                    skill.status(),
                    skill.verified(),
                    skill.locked(),
                    skill.qualityScore(),
                    skill.ratingAvg(),
                    skill.ratingCount(),
                    likeCount,
                    likedByMe,
                    watchedByMe,
                    current != null ? current.version() : null,
                    versionDtos,
                    files,
                    current != null ? current.platforms() : List.of(),
                    skill.roles(),
                    skill.createdAt(),
                    skill.updatedAt()
            );
        });
    }

    public UsageSeriesDto usage(TprPrincipal principal, String name, String scopeKey, int weeks) {
        if (weeks < 1 || weeks > 52) {
            throw new BadInputException("Zeitraum 1 bis 52 Wochen.");
        }
        SkillRef skill = resolveVisibleOrThrow(principal, name, scopeKey);
        return tenantTx.run(principal, () -> {
            long total = jdbc.sql("select coalesce(sum(activations), 0) from skill_usage_daily where skill_id = ?")
                    .param(skill.id()).query(Long.class).single();
            LocalDate end = LocalDate.now(clock.withZone(ZoneOffset.UTC));
            LocalDate start = end.minusDays(7L * weeks - 1);
            Map<Integer, long[]> buckets = new HashMap<>();
            jdbc.sql("""
                            select day, sum(activations) as a, sum(installs) as i
                            from skill_usage_daily
                            where skill_id = ? and day between ? and ?
                            group by day""")
                    .params(skill.id(), start, end)
                    .query(rs -> {
                        int idx = (int) ((rs.getDate("day").toLocalDate().toEpochDay() - start.toEpochDay()) / 7);
                        long[] b = buckets.computeIfAbsent(idx, k -> new long[2]);
                        b[0] += rs.getLong("a");
                        b[1] += rs.getLong("i");
                    });
            List<WeeklyPointDto> weekly = new ArrayList<>(weeks);
            for (int i = 0; i < weeks; i++) {
                long[] b = buckets.getOrDefault(i, new long[2]);
                weekly.add(new WeeklyPointDto(start.plusDays(7L * i), b[0], b[1]));
            }
            return new UsageSeriesDto(total, weekly);
        });
    }

    public void recordUsage(UUID tenantId, UUID skillId, String version, LocalDate day, UUID teamId, int activations, int installs) {
        tenantTx.runVoid(tenantId, () -> jdbc.sql("""
                        insert into skill_usage_daily (tenant_id, skill_id, version, day, team_id, activations, installs)
                        values (?, ?, ?, ?, ?, ?, ?)
                        on conflict (skill_id, version, day, team_id) do update
                          set activations = skill_usage_daily.activations + excluded.activations,
                              installs    = skill_usage_daily.installs + excluded.installs""")
                .params(tenantId, skillId, version, day, teamId == null ? NO_TEAM : teamId, activations, installs)
                .update());
    }

    // -------------------------------------------------------------------------
    // Governance & Metadata Mutations
    // -------------------------------------------------------------------------

    public SkillRef createSkillRecord(UUID tenantId, String name, UUID scopeId, UUID categoryId,
                                      UUID ownerTeamId, UUID createdBy, List<String> roles) {
        SkillName.of(name);
        UUID newId = UUID.randomUUID();
        tenantTx.runVoid(tenantId, () -> {
            try {
                Timestamp now = Timestamp.from(Instant.now(clock));
                jdbc.sql("""
                                insert into skill (id, tenant_id, name, scope_id, category_id, owner_team_id, created_by, status, roles, created_at, updated_at)
                                values (?, ?, ?, ?, ?, ?, ?, 'ACTIVE', ?, ?, ?)""")
                        .params(newId, tenantId, name, scopeId, categoryId, ownerTeamId, createdBy,
                                roles == null ? new String[]{} : roles.toArray(String[]::new), now, now)
                        .update();
            } catch (DuplicateKeyException e) {
                throw new RuleViolationException("Auf dieser Ebene gibt es bereits einen Skill \"" + name + "\".");
            }
        });
        return getSkill(tenantId, newId);
    }

    public void linkTprReferences(UUID tenantId, UUID skillId, UUID versionId, UUID tprItemId, UUID tprVersionId) {
        tenantTx.runVoid(tenantId, () -> {
            if (tprItemId != null) {
                jdbc.sql("update skill set tpr_item_id = ? where id = ?").params(tprItemId, skillId).update();
            }
            if (tprVersionId != null) {
                jdbc.sql("update skill_version set tpr_version_id = ? where id = ?").params(tprVersionId, versionId).update();
            }
        });
    }

    public void setStatus(UUID tenantId, UUID skillId, SkillStatus status, UUID replacedBy) {
        tenantTx.runVoid(tenantId, () -> jdbc.sql(
                "update skill set status = ?, replaced_by_skill_id = ?, updated_at = ? where id = ?")
                .params(status.name(), replacedBy, Timestamp.from(Instant.now(clock)), skillId).update());
    }

    public void setFlags(UUID tenantId, UUID skillId, Boolean verified, Boolean locked) {
        tenantTx.runVoid(tenantId, () -> {
            if (verified != null) jdbc.sql("update skill set verified = ? where id = ?").params(verified, skillId).update();
            if (locked != null) jdbc.sql("update skill set locked = ? where id = ?").params(locked, skillId).update();
        });
    }

    public void setQualityScore(UUID tenantId, UUID skillId, int score) {
        tenantTx.runVoid(tenantId, () -> jdbc.sql("update skill set quality_score = ? where id = ?")
                .params(Math.max(0, Math.min(100, score)), skillId).update());
    }

    // -------------------------------------------------------------------------
    // Internal SQL & Helper Methods
    // -------------------------------------------------------------------------

    Optional<SkillRef> findSkillInTx(UUID skillId) {
        return jdbc.sql(SKILL_SELECT + SKILL_FROM + " where s.id = ?").param(skillId).query(this::mapSkillRef).optional();
    }

    private UUID resolveScopeIdByKey(UUID tenantId, String scopeKey) {
        if (scopeKey == null || scopeKey.isBlank()) return null;
        return tenantTx.run(tenantId, () -> jdbc.sql(
                        "select id from skill_scope where lower(key) = lower(?) limit 1")
                .param(scopeKey.trim())
                .query(UUID.class)
                .optional()
                .orElse(null));
    }

    Map<UUID, String> teamNamesInTx() {
        Map<UUID, String> map = new HashMap<>();
        jdbc.sql("select id, name from team").query(rs -> {
            map.put((UUID) rs.getObject(1), rs.getString(2));
        });
        return map;
    }

    private static VersionSummaryDto toVersionSummary(VersionRef v) {
        return new VersionSummaryDto(
                v.id(),
                v.version(),
                v.versionNumber(),
                v.channel(),
                v.state(),
                v.title(),
                v.description(),
                v.changelog(),
                v.contentSha256(),
                v.securityScore(),
                v.securityFindings(),
                v.platforms(),
                v.publishedAt(),
                v.publishedByName()
        );
    }

    static final String SKILL_SELECT = """
            select s.id, s.tenant_id, s.name, s.scope_id, sc.level, sc.key, sc.name,
                   s.category_id, cat.key, cat.label, s.owner_team_id, s.tpr_item_id,
                   s.status, s.replaced_by_skill_id, s.locked, s.verified, s.quality_score,
                   s.rating_avg, s.rating_count, s.roles, s.created_at, s.updated_at
            """;

    static final String SKILL_FROM = """
            from skill s
            join skill_scope sc on sc.id = s.scope_id
            join skill_category cat on cat.id = s.category_id
            """;

    SkillRef mapSkillRef(ResultSet rs, int rowNum) throws SQLException {
        return new SkillRef(
                rs.getObject(1, UUID.class),
                rs.getObject(2, UUID.class),
                rs.getString(3),
                rs.getObject(4, UUID.class),
                rs.getString(5),
                rs.getString(6),
                rs.getString(7),
                rs.getObject(8, UUID.class),
                rs.getString(9),
                rs.getString(10),
                rs.getObject(11, UUID.class),
                rs.getObject(12, UUID.class),
                rs.getString(13),
                rs.getObject(14, UUID.class),
                rs.getBoolean(15),
                rs.getBoolean(16),
                rs.getInt(17),
                rs.getDouble(18),
                rs.getInt(19),
                readStrings(rs.getArray(20)),
                rs.getTimestamp(21).toInstant(),
                rs.getTimestamp(22).toInstant()
        );
    }

    static List<String> readStrings(Array array) throws SQLException {
        if (array == null) return List.of();
        Object raw = array.getArray();
        if (raw instanceof String[] strings) return List.of(strings);
        if (raw instanceof Object[] objs) return Arrays.stream(objs).map(Object::toString).toList();
        return List.of();
    }

    static SemVer safeSemVer(String v) {
        try {
            return SemVer.parse(v);
        } catch (RuntimeException e) {
            return new SemVer(0, 0, 0, null);
        }
    }

    private static SemVer parseSemVerForNotFound(String v) {
        try {
            return SemVer.parse(v);
        } catch (BadInputException e) {
            throw new NotFoundException("Diese Version gibt es nicht: " + v);
        }
    }
}
