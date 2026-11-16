package de.papplic.ccr.skillcatalog;

import de.papplic.ccr.common.BadInputException;
import de.papplic.ccr.common.LineDiff;
import de.papplic.ccr.common.NotFoundException;
import de.papplic.ccr.common.RuleViolationException;
import de.papplic.ccr.common.SemVer;
import de.papplic.ccr.common.SkillEnums.SkillStatus;
import de.papplic.ccr.common.SkillName;
import de.papplic.ccr.common.TenantTx;
import de.papplic.ccr.common.VersionRange;
import de.papplic.ccr.common.events.GovernanceEvents.SkillIssueReported;
import de.papplic.ccr.iam.TprPrincipal;
import de.papplic.ccr.org.OrgModels.CategoryDto;
import de.papplic.ccr.org.OrgModels.ScopeDto;
import de.papplic.ccr.org.OrgService;
import de.papplic.ccr.skillcatalog.SkillCatalogModels.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Array;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.*;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Slf4j
public class SkillCatalogService {

    private static final int RRF_K = 60;
    private static final int TREND_MIN_BASELINE = 5;
    private static final UUID NO_TEAM = new UUID(0L, 0L);

    private final JdbcClient jdbc;
    private final TenantTx tenantTx;
    private final OrgService orgService;
    private final SemanticEmbeddingIndexer embeddingIndexer;
    private final SkillBundleService bundleService;
    private final ApplicationEventPublisher events;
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

    public List<VersionRef> versions(UUID tenantId, UUID skillId) {
        return tenantTx.run(tenantId, () -> jdbc.sql(VERSION_SELECT + " where v.skill_id = ?")
                .param(skillId).query(this::mapVersionRef).list().stream()
                .sorted(Comparator.comparing((VersionRef v) -> safeSemVer(v.version())).reversed()
                        .thenComparing(VersionRef::versionNumber, Comparator.reverseOrder()))
                .toList());
    }

    public Optional<VersionRef> version(UUID tenantId, UUID skillId, String version) {
        SemVer parsed = SemVer.parse(version);
        return versions(tenantId, skillId).stream()
                .filter(v -> safeSemVer(v.version()).equals(parsed))
                .findFirst();
    }

    public VersionRef versionById(UUID tenantId, UUID versionId) {
        return tenantTx.run(tenantId, () -> jdbc.sql(VERSION_SELECT + " where v.id = ?")
                .param(versionId).query(this::mapVersionRef).optional()
                .orElseThrow(() -> new NotFoundException("Diese Version gibt es nicht.")));
    }

    public Optional<VersionRef> latestPublished(UUID tenantId, UUID skillId, boolean includeBeta) {
        return versions(tenantId, skillId).stream()
                .filter(v -> "PUBLISHED".equals(v.state()))
                .filter(v -> includeBeta || "STABLE".equals(v.channel()))
                .findFirst();
    }

    public Optional<VersionRef> resolveRange(UUID tenantId, UUID skillId, VersionRange range, boolean includeBeta) {
        return versions(tenantId, skillId).stream()
                .filter(v -> "PUBLISHED".equals(v.state()))
                .filter(v -> range.matches(safeSemVer(v.version()), includeBeta))
                .findFirst();
    }

    public List<SkillFileRef> files(UUID tenantId, UUID versionId) {
        return tenantTx.run(tenantId, () -> jdbc.sql("""
                        select path, media_type, description, size_bytes, content
                        from skill_file
                        where version_id = ?
                        order by case when path = 'SKILL.md' then 0 else 1 end, path""")
                .param(versionId)
                .query((rs, i) -> new SkillFileRef(
                        rs.getString(1), rs.getString(2), rs.getString(3), rs.getLong(4), rs.getString(5)))
                .list());
    }

    public List<UUID> watchers(UUID tenantId, UUID skillId) {
        return tenantTx.run(tenantId, () -> jdbc.sql("select user_id from skill_watch where skill_id = ?")
                .param(skillId).query(UUID.class).list());
    }

    // -------------------------------------------------------------------------
    // Catalog Search, Facets & Trends (Hybrid RRF: FTS + Semantic pgvector/JSON)
    // -------------------------------------------------------------------------

    public SkillPageDto search(TprPrincipal principal, SearchCriteria criteria) {
        UUID tenantId = principal.tenantId();
        UUID userId = principal.userId();
        return tenantTx.run(principal, () -> {
            List<SkillCandidateRow> rows = candidatesInTx(tenantId, userId, criteria);
            Map<UUID, Long> activations = totalActivationsInTx();
            String orderedBy;
            if (criteria.q() != null) {
                Map<UUID, Double> score = relevanceInTx(tenantId, criteria.q());
                rows = rows.stream()
                        .filter(r -> score.containsKey(r.skill().id()))
                        .sorted(Comparator.comparing((SkillCandidateRow r) -> score.get(r.skill().id())).reversed()
                                .thenComparing(r -> r.skill().name()))
                        .toList();
                orderedBy = "relevance";
            } else {
                Comparator<SkillCandidateRow> cmp = switch (criteria.sort()) {
                    case "rating" -> Comparator.comparingDouble((SkillCandidateRow r) -> r.skill().ratingAvg()).reversed()
                            .thenComparing(Comparator.comparingInt((SkillCandidateRow r) -> r.skill().ratingCount()).reversed());
                    case "recent" -> Comparator.comparing((SkillCandidateRow r) -> r.skill().updatedAt()).reversed();
                    default -> {
                        Map<UUID, Double> trend = trendScoresInTx();
                        yield Comparator.comparingDouble((SkillCandidateRow r) ->
                                        trend.getOrDefault(r.skill().id(), Double.NEGATIVE_INFINITY)).reversed()
                                .thenComparing(Comparator.comparingLong((SkillCandidateRow r) ->
                                        activations.getOrDefault(r.skill().id(), 0L)).reversed());
                    }
                };
                rows = rows.stream().sorted(cmp.thenComparing(r -> r.skill().name())).toList();
                orderedBy = criteria.sort();
            }

            Set<UUID> liked = likedSkillIdsInTx(userId);
            Set<UUID> watched = watchedSkillIdsInTx(userId);
            Map<UUID, Long> likeCounts = likeCountsInTx();
            Map<UUID, String> teamNames = teamNamesInTx();

            int from = Math.min(criteria.page() * criteria.size(), rows.size());
            int to = Math.min(from + criteria.size(), rows.size());
            List<SkillCardDto> items = rows.subList(from, to).stream()
                    .map(r -> toCardDto(r, activations, likeCounts, liked, watched, teamNames))
                    .toList();
            return new SkillPageDto(items, rows.size(), criteria.page(), criteria.size(), orderedBy);
        });
    }

    public FacetsDto facets(TprPrincipal principal, SearchCriteria criteria) {
        UUID tenantId = principal.tenantId();
        UUID userId = principal.userId();
        return tenantTx.run(principal, () -> {
            List<SkillCandidateRow> rows = candidatesInTx(tenantId, userId, criteria.withoutCategory());
            if (criteria.q() != null) {
                Map<UUID, Double> score = relevanceInTx(tenantId, criteria.q());
                rows = rows.stream().filter(r -> score.containsKey(r.skill().id())).toList();
            }
            Map<String, Long> counts = rows.stream()
                    .collect(Collectors.groupingBy(r -> r.skill().categoryKey(), Collectors.counting()));
            List<CategoryCountDto> cats = new ArrayList<>();
            for (CategoryDto cv : listCategoriesInTx()) {
                cats.add(new CategoryCountDto(cv.key(), cv.label(), counts.getOrDefault(cv.key(), 0L), cv.chip()));
            }
            return new FacetsDto(rows.size(), cats);
        });
    }

    public List<TrendDto> trends(TprPrincipal principal) {
        UUID tenantId = principal.tenantId();
        UUID userId = principal.userId();
        return tenantTx.run(principal, () -> {
            Set<UUID> visible = orgService.visibleScopeIds(tenantId, userId);
            Map<UUID, Double> scores = trendScoresInTx();
            List<Map.Entry<UUID, Double>> sorted = scores.entrySet().stream()
                    .sorted(Map.Entry.<UUID, Double>comparingByValue().reversed())
                    .limit(50)
                    .toList();
            List<TrendDto> out = new ArrayList<>();
            for (var entry : sorted) {
                Optional<SkillRef> opt = findSkillInTx(entry.getKey());
                if (opt.isPresent()) {
                    SkillRef s = opt.get();
                    if (visible.contains(s.scopeId()) && "ACTIVE".equals(s.status())) {
                        String title = latestTitleInTx(s.id()).orElse(s.name());
                        out.add(new TrendDto(s.id(), s.name(), title, entry.getValue()));
                        if (out.size() == 3) break;
                    }
                }
            }
            return out;
        });
    }

    // -------------------------------------------------------------------------
    // Skill Detail, Files, Diff, Usage, Social (Likes / Watch / Comments)
    // -------------------------------------------------------------------------

    public SkillDetailDto detail(TprPrincipal principal, String name, String scopeKey, String versionParam) {
        UUID tenantId = principal.tenantId();
        UUID userId = principal.userId();
        SkillRef skill = resolveVisibleOrThrow(principal, name, scopeKey);
        return tenantTx.run(principal, () -> {
            List<VersionRef> versions = jdbc.sql(VERSION_SELECT + " where v.skill_id = ?")
                    .param(skill.id()).query(this::mapVersionRef).list().stream()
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

    public List<FileDto> listFiles(TprPrincipal principal, String name, String scopeKey, String versionParam) {
        SkillRef skill = resolveVisibleOrThrow(principal, name, scopeKey);
        VersionRef v = findVersionOrNotFound(principal.tenantId(), skill.id(), versionParam);
        return tenantTx.run(principal, () -> jdbc.sql("""
                        select id, path, media_type, description, size_bytes
                        from skill_file where version_id = ?
                        order by case when path = 'SKILL.md' then 0 else 1 end, path""")
                .param(v.id())
                .query((rs, i) -> new FileDto(
                        rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3), rs.getString(4), rs.getLong(5)))
                .list());
    }

    public FileContentDto getFileContent(TprPrincipal principal, String name, String scopeKey, String versionParam, String path) {
        SkillRef skill = resolveVisibleOrThrow(principal, name, scopeKey);
        VersionRef v = findVersionOrNotFound(principal.tenantId(), skill.id(), versionParam);
        return files(principal.tenantId(), v.id()).stream()
                .filter(f -> f.path().equals(path))
                .findFirst()
                .map(f -> new FileContentDto(f.path(), f.mediaType(), f.content()))
                .orElseThrow(() -> new NotFoundException("Diese Datei gibt es in der Version nicht."));
    }

    public DiffDto diff(TprPrincipal principal, String name, String scopeKey, String from, String to) {
        SkillRef skill = resolveVisibleOrThrow(principal, name, scopeKey);
        VersionRef fromVer = findVersionOrNotFound(principal.tenantId(), skill.id(), from);
        VersionRef toVer = findVersionOrNotFound(principal.tenantId(), skill.id(), to);
        Map<String, String> a = fileMap(principal.tenantId(), fromVer.id());
        Map<String, String> b = fileMap(principal.tenantId(), toVer.id());
        TreeSet<String> paths = new TreeSet<>(a.keySet());
        paths.addAll(b.keySet());
        List<FileDiffDto> diffs = new ArrayList<>();
        for (String p : paths) {
            String x = a.get(p);
            String y = b.get(p);
            String status = x == null ? "ADDED" : y == null ? "REMOVED" : x.equals(y) ? "UNCHANGED" : "MODIFIED";
            List<LineDiff.Line> lines = "UNCHANGED".equals(status) ? List.of() : LineDiff.diff(x, y);
            diffs.add(new FileDiffDto(p, status, lines));
        }
        return new DiffDto(from, to, diffs);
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

    public void setWatch(TprPrincipal principal, String name, String scopeKey, boolean on) {
        SkillRef skill = resolveVisibleOrThrow(principal, name, scopeKey);
        tenantTx.runVoid(principal, () -> {
            if (on) {
                jdbc.sql("insert into skill_watch (tenant_id, user_id, skill_id, created_at) values (?, ?, ?, ?) on conflict do nothing")
                        .params(principal.tenantId(), principal.userId(), skill.id(), Timestamp.from(Instant.now(clock)))
                        .update();
            } else {
                jdbc.sql("delete from skill_watch where user_id = ? and skill_id = ?")
                        .params(principal.userId(), skill.id())
                        .update();
            }
        });
    }

    public Map<String, Object> toggleLike(TprPrincipal principal, String name, String scopeKey) {
        SkillRef skill = resolveVisibleOrThrow(principal, name, scopeKey);
        return tenantTx.run(principal, () -> {
            boolean exists = jdbc.sql("select count(*) from skill_like where user_id = ? and skill_id = ?")
                    .params(principal.userId(), skill.id()).query(Integer.class).single() > 0;
            if (exists) {
                jdbc.sql("delete from skill_like where user_id = ? and skill_id = ?")
                        .params(principal.userId(), skill.id()).update();
            } else {
                jdbc.sql("insert into skill_like (tenant_id, user_id, skill_id, created_at) values (?, ?, ?, ?)")
                        .params(principal.tenantId(), principal.userId(), skill.id(), Timestamp.from(Instant.now(clock)))
                        .update();
            }
            long count = jdbc.sql("select count(*) from skill_like where skill_id = ?")
                    .param(skill.id()).query(Long.class).single();
            return Map.of("liked", !exists, "likeCount", count);
        });
    }

    public List<CommentDto> listComments(TprPrincipal principal, String name, String scopeKey) {
        SkillRef skill = resolveVisibleOrThrow(principal, name, scopeKey);
        return tenantTx.run(principal, () -> jdbc.sql("""
                        select c.id, c.user_id, coalesce(u.display_name, u.username), u.avatar_color, c.content, c.created_at
                        from skill_comment c
                        join app_user u on u.id = c.user_id
                        where c.skill_id = ?
                        order by c.created_at desc""")
                .param(skill.id())
                .query((rs, i) -> new CommentDto(
                        rs.getObject(1, UUID.class),
                        rs.getObject(2, UUID.class),
                        rs.getString(3),
                        rs.getString(4),
                        rs.getString(5),
                        rs.getTimestamp(6).toInstant()))
                .list());
    }

    public CommentDto addComment(TprPrincipal principal, String name, String scopeKey, CreateCommentRequest req) {
        SkillRef skill = resolveVisibleOrThrow(principal, name, scopeKey);
        UUID id = UUID.randomUUID();
        Instant now = Instant.now(clock);
        tenantTx.runVoid(principal, () -> jdbc.sql("""
                        insert into skill_comment (id, tenant_id, skill_id, user_id, content, created_at)
                        values (?, ?, ?, ?, ?, ?)""")
                .params(id, principal.tenantId(), skill.id(), principal.userId(), req.content().trim(), Timestamp.from(now))
                .update());
        return listComments(principal, name, scopeKey).stream()
                .filter(c -> c.id().equals(id))
                .findFirst()
                .orElseThrow();
    }

    // -------------------------------------------------------------------------
    // Ratings & Issues (Hare-Niemeyer Distribution)
    // -------------------------------------------------------------------------

    private record RatingRow(UUID id, UUID userId, int stars, String comment, boolean anonymous, String version, Instant createdAt) {}

    public RatingPageDto listRatings(TprPrincipal principal, String name, String scopeKey, int page, int size) {
        SkillRef skill = resolveVisibleOrThrow(principal, name, scopeKey);
        return tenantTx.run(principal, () -> {
            List<RatingRow> all = new ArrayList<>(ratingRowsInTx(skill.id()));
            all.sort(Comparator.comparing((RatingRow r) -> !r.userId().equals(principal.userId())));
            int from = Math.min(page * size, all.size());
            int to = Math.min(from + size, all.size());
            Map<UUID, UserDisplay> users = userDisplayMapInTx();
            return new RatingPageDto(
                    all.subList(from, to).stream().map(r -> toRatingDto(r, principal.userId(), users)).toList(),
                    all.size());
        });
    }

    public RatingSummaryDto ratingSummary(TprPrincipal principal, String name, String scopeKey) {
        SkillRef skill = resolveVisibleOrThrow(principal, name, scopeKey);
        return tenantTx.run(principal, () -> {
            List<RatingRow> all = ratingRowsInTx(skill.id());
            int[] counts = new int[4];
            for (RatingRow r : all) {
                counts[r.stars() >= 5 ? 0 : r.stars() == 4 ? 1 : r.stars() == 3 ? 2 : 3]++;
            }
            int[] pct = hareNiemeyerPercentages(counts, all.size());
            Optional<RatingRow> featured = all.stream()
                    .filter(r -> r.comment() != null && !r.comment().isBlank())
                    .max(Comparator.comparingInt(RatingRow::stars).thenComparing(RatingRow::createdAt));
            Map<UUID, UserDisplay> users = userDisplayMapInTx();
            return new RatingSummaryDto(
                    avgStars(all), all.size(), pct[0], pct[1], pct[2], pct[3],
                    featured.map(r -> toRatingDto(r, principal.userId(), users)).orElse(null));
        });
    }

    public RatingDto rate(TprPrincipal principal, String name, String scopeKey, RateRequest req) {
        SkillRef skill = resolveVisibleOrThrow(principal, name, scopeKey);
        return tenantTx.run(principal, () -> {
            String version = (req.version() != null && !req.version().isBlank())
                    ? req.version().trim()
                    : jdbc.sql("""
                                    select version from skill_version
                                    where skill_id = ? and state = 'PUBLISHED' and channel = 'STABLE'
                                    order by version_number desc, published_at desc limit 1""")
                            .param(skill.id()).query(String.class).optional().orElse("1.0.0");
            Timestamp now = Timestamp.from(Instant.now(clock));
            String comment = req.comment() == null || req.comment().isBlank() ? null : req.comment().strip();
            jdbc.sql("""
                            insert into skill_rating (id, tenant_id, skill_id, version, user_id, stars, comment, anonymous, created_at, updated_at)
                            values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                            on conflict (skill_id, user_id) do update set
                                version = excluded.version,
                                stars = excluded.stars,
                                comment = excluded.comment,
                                anonymous = excluded.anonymous,
                                updated_at = excluded.updated_at""")
                    .params(UUID.randomUUID(), principal.tenantId(), skill.id(), version, principal.userId(),
                            req.stars(), comment, req.anonymous(), now, now)
                    .update();
            List<RatingRow> all = ratingRowsInTx(skill.id());
            jdbc.sql("update skill set rating_avg = ?, rating_count = ? where id = ?")
                    .params(avgStars(all), all.size(), skill.id()).update();
            Map<UUID, UserDisplay> users = userDisplayMapInTx();
            return all.stream()
                    .filter(r -> r.userId().equals(principal.userId()))
                    .findFirst()
                    .map(r -> toRatingDto(r, principal.userId(), users))
                    .orElseThrow();
        });
    }

    public void deleteRating(TprPrincipal principal, String name, String scopeKey) {
        SkillRef skill = resolveVisibleOrThrow(principal, name, scopeKey);
        tenantTx.runVoid(principal, () -> {
            jdbc.sql("delete from skill_rating where skill_id = ? and user_id = ?")
                    .params(skill.id(), principal.userId()).update();
            List<RatingRow> all = ratingRowsInTx(skill.id());
            jdbc.sql("update skill set rating_avg = ?, rating_count = ? where id = ?")
                    .params(avgStars(all), all.size(), skill.id()).update();
        });
    }

    public void reportIssue(TprPrincipal principal, String name, String scopeKey, String text) {
        SkillRef skill = resolveVisibleOrThrow(principal, name, scopeKey);
        tenantTx.runVoid(principal, () -> {
            String display = jdbc.sql("select coalesce(display_name, username) from app_user where id = ?")
                    .param(principal.userId()).query(String.class).optional().orElse(principal.username());
            events.publishEvent(new SkillIssueReported(
                    principal.tenantId(), skill.id(), skill.name(), skill.ownerTeamId(),
                    principal.userId(), display, text.strip()));
        });
    }

    // -------------------------------------------------------------------------
    // Direct Creation, Publishing & Governance Mutations
    // -------------------------------------------------------------------------

    public SkillDetailDto createDirectSkill(TprPrincipal principal, CreateSkillRequest req) {
        UUID tenantId = principal.tenantId();
        String slug = SkillName.of(req.name().trim()).value();
        UUID targetScopeId = req.scopeId() != null ? req.scopeId() : orgService.companyScope(tenantId).id();

        Map<String, String> companionFiles = new LinkedHashMap<>();
        if (req.files() != null) {
            for (SkillFileInput f : req.files()) {
                bundleService.validateFileName(f.fileName());
                companionFiles.put(f.fileName(), f.fileContent());
            }
        }
        String title = (req.title() != null && !req.title().isBlank()) ? req.title().trim() : slug;
        String description = req.description() != null ? req.description().trim() : "";
        var bundle = bundleService.createBundle(slug, description, req.contentMarkdown(), companionFiles);
        String skillMd = bundle.files().get("SKILL.md");

        StringBuilder allContent = new StringBuilder(skillMd);
        companionFiles.values().forEach(c -> allContent.append('\n').append(c));
        SecurityScanner.ScanResult scan = SecurityScanner.scan(allContent.toString());

        UUID skillId = tenantTx.run(principal, () -> {
            CategoryDto category = orgService.getCategory(tenantId, req.categoryId());
            try {
                UUID newId = UUID.randomUUID();
                jdbc.sql("""
                                insert into skill (id, tenant_id, name, scope_id, category_id, owner_team_id, created_by, status, quality_score, roles, created_at, updated_at)
                                values (?, ?, ?, ?, ?, ?, ?, 'ACTIVE', ?, ?, ?, ?)""")
                        .params(newId, tenantId, slug, targetScopeId, category.id(), category.ownerTeamId(),
                                principal.userId(), scan.score(), new String[]{},
                                Timestamp.from(Instant.now(clock)), Timestamp.from(Instant.now(clock)))
                        .update();
                return newId;
            } catch (DuplicateKeyException e) {
                throw new RuleViolationException("Auf dieser Ebene gibt es bereits einen Skill \"" + slug + "\".");
            }
        });

        List<SkillFileRef> fileRefs = new ArrayList<>();
        fileRefs.add(new SkillFileRef("SKILL.md", "text/markdown", "Hauptdatei",
                skillMd.getBytes(StandardCharsets.UTF_8).length, skillMd));
        if (req.files() != null) {
            for (SkillFileInput f : req.files()) {
                String c = bundle.files().get(f.fileName());
                fileRefs.add(new SkillFileRef(f.fileName(), guessMediaType(f.fileName()),
                        f.fileDescription(), c.getBytes(StandardCharsets.UTF_8).length, c));
            }
        }

        publishVersionInternal(new PublishVersionCmd(
                tenantId, skillId, "1.0.0", title, description, skillMd,
                "{}", "Initial release", sha256Hex(skillMd), null,
                List.of("claude-code", "cursor"), null, principal.userId(), fileRefs), scan);

        return detail(principal, slug, null, null);
    }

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

    public VersionRef publishVersion(PublishVersionCmd cmd) {
        StringBuilder sb = new StringBuilder(cmd.contentMarkdown() != null ? cmd.contentMarkdown() : "");
        if (cmd.files() != null) {
            cmd.files().forEach(f -> sb.append('\n').append(f.content() != null ? f.content() : ""));
        }
        return publishVersionInternal(cmd, SecurityScanner.scan(sb.toString()));
    }

    private VersionRef publishVersionInternal(PublishVersionCmd cmd, SecurityScanner.ScanResult scan) {
        SemVer parsed = SemVer.parse(cmd.version());
        VersionRef created = tenantTx.run(cmd.tenantId(), () -> {
            SkillRef skill = findSkillInTx(cmd.skillId())
                    .orElseThrow(() -> new NotFoundException("Skill not found: " + cmd.skillId()));
            List<VersionRef> existing = jdbc.sql(VERSION_SELECT + " where v.skill_id = ?")
                    .param(cmd.skillId()).query(this::mapVersionRef).list();

            Optional<VersionRef> max = existing.stream()
                    .max(Comparator.comparing(v -> safeSemVer(v.version())));
            if (max.isPresent()) {
                SemVer maxVer = safeSemVer(max.get().version());
                int cmp = parsed.compareTo(maxVer);
                if (cmp == 0 || existing.stream().anyMatch(v -> safeSemVer(v.version()).equals(parsed))) {
                    throw new RuleViolationException("Version " + parsed + " gibt es bereits – veröffentlichte Versionen sind unveränderlich.");
                }
                if (cmp < 0) {
                    throw new RuleViolationException("Version " + parsed + " muss höher sein als die neueste Version " + maxVer + ".");
                }
            }

            int nextVersionNum = existing.stream().mapToInt(VersionRef::versionNumber).max().orElse(0) + 1;
            String channel = parsed.isPrerelease() ? "BETA" : "STABLE";
            UUID versionId = UUID.randomUUID();
            Timestamp now = Timestamp.from(Instant.now(clock));

            String contentMd = cmd.contentMarkdown();
            if ((contentMd == null || contentMd.isBlank()) && cmd.files() != null) {
                contentMd = cmd.files().stream()
                        .filter(f -> "SKILL.md".equalsIgnoreCase(f.path()))
                        .map(SkillFileRef::content)
                        .findFirst().orElse("");
            }
            if (contentMd == null) contentMd = "";
            String title = (cmd.title() != null && !cmd.title().isBlank()) ? cmd.title().trim() : skill.name();
            String desc = cmd.description() != null ? cmd.description() : "";
            String fm = (cmd.frontmatterJson() != null && !cmd.frontmatterJson().isBlank()) ? cmd.frontmatterJson() : "{}";
            String sha = (cmd.contentSha256() != null && !cmd.contentSha256().isBlank())
                    ? cmd.contentSha256() : sha256Hex(contentMd);

            jdbc.sql("""
                            insert into skill_version (
                                id, tenant_id, skill_id, version, version_number, channel, state,
                                title, description, content_markdown, frontmatter, changelog,
                                content_sha256, bundle_ref, platforms, security_score, security_findings,
                                submission_id, published_by, published_at)
                            values (?, ?, ?, ?, ?, ?, 'PUBLISHED', ?, ?, ?, cast(? as jsonb), ?, ?, ?, ?, ?, ?, ?, ?, ?)""")
                    .params(versionId, cmd.tenantId(), cmd.skillId(), parsed.toString(), nextVersionNum, channel,
                            title, desc, contentMd, fm, cmd.changelog(), sha, cmd.bundleRef(),
                            cmd.platforms() == null ? new String[]{} : cmd.platforms().toArray(String[]::new),
                            scan.score(), scan.findings(), cmd.submissionId(), cmd.publishedBy(), now)
                    .update();

            if (cmd.files() != null) {
                for (SkillFileRef f : cmd.files()) {
                    String c = f.content() != null ? f.content() : "";
                    jdbc.sql("""
                                    insert into skill_file (id, tenant_id, version_id, path, media_type, description, size_bytes, content, created_at)
                                    values (?, ?, ?, ?, ?, ?, ?, ?, ?)""")
                            .params(UUID.randomUUID(), cmd.tenantId(), versionId, f.path(),
                                    f.mediaType() != null ? f.mediaType() : "text/markdown",
                                    f.description(), c.getBytes(StandardCharsets.UTF_8).length, c, now)
                            .update();
                }
            }

            jdbc.sql("""
                            update skill
                            set current_version_id = ?, updated_at = greatest(updated_at, ?), version = version + 1
                            where id = ?""")
                    .params(versionId, now, cmd.skillId())
                    .update();

            return jdbc.sql(VERSION_SELECT + " where v.id = ?").param(versionId).query(this::mapVersionRef).single();
        });

        try {
            embeddingIndexer.indexVersion(cmd.tenantId(), created.id());
        } catch (RuntimeException ex) {
            log.warn("Non-fatal embedding indexing failure for version {}: {}", created.id(), ex.getMessage());
        }
        return created;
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

    public void markVersionRevoked(UUID tenantId, UUID versionId) {
        tenantTx.runVoid(tenantId, () -> jdbc.sql(
                "update skill_version set state = 'REVOKED' where id = ? and state = 'PUBLISHED'")
                .param(versionId).update());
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

    public byte[] exportSkillZip(TprPrincipal principal, String name, String scopeKey, String versionParam) {
        SkillRef skill = resolveVisibleOrThrow(principal, name, scopeKey);
        VersionRef v = versionParam != null && !versionParam.isBlank()
                ? findVersionOrNotFound(principal.tenantId(), skill.id(), versionParam)
                : latestPublished(principal.tenantId(), skill.id(), true)
                        .orElseThrow(() -> new NotFoundException("Keine veröffentlichte Version gefunden."));
        List<SkillFileRef> fileList = files(principal.tenantId(), v.id());
        Map<String, String> map = new LinkedHashMap<>();
        for (SkillFileRef f : fileList) {
            map.put(f.path(), f.content() != null ? f.content() : "");
        }
        return bundleService.createZip(new SkillBundleService.SkillBundle(map));
    }

    // -------------------------------------------------------------------------
    // Internal SQL & Helper Methods
    // -------------------------------------------------------------------------

    private Optional<SkillRef> findSkillInTx(UUID skillId) {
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

    private VersionRef findVersionOrNotFound(UUID tenantId, UUID skillId, String versionParam) {
        try {
            SemVer parsed = SemVer.parse(versionParam);
            return versions(tenantId, skillId).stream()
                    .filter(v -> safeSemVer(v.version()).equals(parsed))
                    .findFirst()
                    .orElseThrow(() -> new NotFoundException("Diese Version gibt es nicht: " + versionParam));
        } catch (BadInputException e) {
            throw new NotFoundException("Diese Version gibt es nicht: " + versionParam);
        }
    }

    private Map<String, String> fileMap(UUID tenantId, UUID versionId) {
        Map<String, String> m = new HashMap<>();
        for (SkillFileRef f : files(tenantId, versionId)) {
            m.put(f.path(), f.content() == null ? "" : f.content());
        }
        return m;
    }

    private record SkillCandidateRow(SkillRef skill, String lvVersion, String lvTitle, String lvDescription, List<String> lvPlatforms) {}

    private List<SkillCandidateRow> candidatesInTx(UUID tenantId, UUID userId, SearchCriteria c) {
        Set<UUID> visible = orgService.visibleScopeIds(tenantId, userId);
        if (visible.isEmpty()) return List.of();

        StringBuilder sql = new StringBuilder(SKILL_SELECT + """
                , lv.version as lv_version, lv.title as lv_title, lv.description as lv_description, lv.platforms as lv_platforms
                from skill s
                join skill_scope sc on sc.id = s.scope_id
                join skill_category cat on cat.id = s.category_id
                join lateral (
                    select v.version, v.title, v.description, v.platforms
                    from skill_version v
                    where v.skill_id = s.id and v.state = 'PUBLISHED' and v.channel = 'STABLE'
                    order by v.version_number desc, v.published_at desc limit 1
                ) lv on true
                where s.status <> 'ARCHIVED' and s.scope_id = any(cast(:scopes as uuid[]))""");

        Map<String, Object> params = new HashMap<>();
        params.put("scopes", visible.toArray(UUID[]::new));
        if (c.category() != null && !c.category().isBlank()) {
            sql.append(" and cat.key = :category");
            params.put("category", c.category().trim());
        }
        if (!c.roles().isEmpty()) {
            sql.append(" and s.roles && cast(:roles as text[])");
            params.put("roles", c.roles().toArray(String[]::new));
        }
        if (!c.levels().isEmpty()) {
            sql.append(" and sc.level = any(cast(:levels as text[]))");
            params.put("levels", c.levels().toArray(String[]::new));
        }
        if (c.minRating() != null) {
            sql.append(" and s.rating_avg >= :minRating");
            params.put("minRating", c.minRating());
        }
        if (c.platform() != null && !c.platform().isBlank()) {
            sql.append(" and :platform = any(lv.platforms)");
            params.put("platform", c.platform().trim());
        }
        if (Boolean.TRUE.equals(c.verified())) {
            sql.append(" and s.verified = true");
        }

        var spec = jdbc.sql(sql.toString());
        for (var e : params.entrySet()) {
            spec = spec.param(e.getKey(), e.getValue());
        }
        return spec.query((rs, i) -> new SkillCandidateRow(
                mapSkillRef(rs, i),
                rs.getString("lv_version"),
                rs.getString("lv_title"),
                rs.getString("lv_description"),
                readStrings(rs.getArray("lv_platforms"))
        )).list();
    }

    private LinkedHashMap<UUID, Double> fullTextInTx(String q) {
        String prefix = Arrays.stream(q.toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{N}]+"))
                .filter(t -> t.length() >= 3)
                .map(t -> t + ":*")
                .collect(Collectors.joining(" & "));
        String like = "%" + q.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
        String tsq = "websearch_to_tsquery('german', :q) || websearch_to_tsquery('simple', :q)"
                + (prefix.isEmpty() ? "" : " || to_tsquery('simple', :prefix)");
        LinkedHashMap<UUID, Double> out = new LinkedHashMap<>();
        var spec = jdbc.sql("""
                        select s.id,
                               max(ts_rank_cd(v.search_fts, %s)) +
                               max(case when s.name ilike :like escape '\\' then 1.0 else 0 end) as rank
                        from skill s
                        join skill_version v on v.skill_id = s.id and v.state = 'PUBLISHED'
                        where v.search_fts @@ (%s) or s.name ilike :like escape '\\'
                        group by s.id
                        order by rank desc""".formatted(tsq, tsq))
                .param("q", q)
                .param("like", like);
        if (!prefix.isEmpty()) {
            spec = spec.param("prefix", prefix);
        }
        spec.query(rs -> {
            out.put((UUID) rs.getObject(1), rs.getDouble(2));
        });
        return out;
    }

    private Map<UUID, Double> relevanceInTx(UUID tenantId, String q) {
        Map<UUID, Double> score = new HashMap<>();
        int pos = 0;
        for (UUID id : fullTextInTx(q).keySet()) {
            score.merge(id, 1.0 / (RRF_K + ++pos), Double::sum);
        }
        pos = 0;
        for (UUID id : embeddingIndexer.nearestSkills(tenantId, q, 20).keySet()) {
            score.merge(id, 1.0 / (RRF_K + ++pos), Double::sum);
        }
        return score;
    }

    private Map<UUID, Long> totalActivationsInTx() {
        Map<UUID, Long> out = new HashMap<>();
        jdbc.sql("select skill_id, sum(activations) as s from skill_usage_daily group by skill_id")
                .query(rs -> {
                    out.put((UUID) rs.getObject("skill_id"), rs.getLong("s"));
                });
        return out;
    }

    private Map<UUID, Double> trendScoresInTx() {
        LocalDate t = LocalDate.now(clock.withZone(ZoneOffset.UTC));
        Map<UUID, Double> out = new HashMap<>();
        jdbc.sql("""
                        select skill_id,
                               coalesce(sum(activations) filter (where day > :curStart), 0) as cur,
                               coalesce(sum(activations) filter (where day <= :curStart), 0) as prev
                        from skill_usage_daily
                        where day > :prevStart and day <= :today
                        group by skill_id""")
                .param("curStart", t.minusDays(7))
                .param("prevStart", t.minusDays(14))
                .param("today", t)
                .query(rs -> {
                    long cur = rs.getLong("cur");
                    long prev = rs.getLong("prev");
                    if (prev >= TREND_MIN_BASELINE) {
                        double g = BigDecimal.valueOf((cur - prev) * 100.0 / prev)
                                .setScale(1, RoundingMode.HALF_UP).doubleValue();
                        out.put((UUID) rs.getObject("skill_id"), g);
                    }
                });
        return out;
    }

    private Optional<String> latestTitleInTx(UUID skillId) {
        return jdbc.sql("""
                        select title from skill_version
                        where skill_id = ? and state = 'PUBLISHED'
                        order by version_number desc, published_at desc limit 1""")
                .param(skillId).query(String.class).optional();
    }

    private List<CategoryDto> listCategoriesInTx() {
        return jdbc.sql("""
                        select c.id, c.key, c.label, c.owner_team_id, t.name, c.sort_order, c.chip
                        from skill_category c
                        left join team t on t.id = c.owner_team_id
                        order by c.sort_order, c.label""")
                .query((rs, i) -> new CategoryDto(
                        rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3),
                        rs.getObject(4, UUID.class), rs.getString(5), rs.getInt(6), rs.getBoolean(7)))
                .list();
    }

    private Set<UUID> likedSkillIdsInTx(UUID userId) {
        return new HashSet<>(jdbc.sql("select skill_id from skill_like where user_id = ?")
                .param(userId).query(UUID.class).list());
    }

    private Set<UUID> watchedSkillIdsInTx(UUID userId) {
        return new HashSet<>(jdbc.sql("select skill_id from skill_watch where user_id = ?")
                .param(userId).query(UUID.class).list());
    }

    private Map<UUID, Long> likeCountsInTx() {
        Map<UUID, Long> map = new HashMap<>();
        jdbc.sql("select skill_id, count(*) from skill_like group by skill_id")
                .query(rs -> {
                    map.put((UUID) rs.getObject(1), rs.getLong(2));
                });
        return map;
    }

    private Map<UUID, String> teamNamesInTx() {
        Map<UUID, String> map = new HashMap<>();
        jdbc.sql("select id, name from team").query(rs -> {
            map.put((UUID) rs.getObject(1), rs.getString(2));
        });
        return map;
    }

    private List<RatingRow> ratingRowsInTx(UUID skillId) {
        return jdbc.sql("""
                        select id, user_id, stars, comment, anonymous, version, created_at
                        from skill_rating
                        where skill_id = ?
                        order by created_at desc""")
                .param(skillId)
                .query((rs, i) -> new RatingRow(
                        rs.getObject(1, UUID.class),
                        rs.getObject(2, UUID.class),
                        rs.getInt(3),
                        rs.getString(4),
                        rs.getBoolean(5),
                        rs.getString(6),
                        rs.getTimestamp(7).toInstant()))
                .list();
    }

    private record UserDisplay(String name, String teamName) {}

    private Map<UUID, UserDisplay> userDisplayMapInTx() {
        Map<UUID, UserDisplay> map = new HashMap<>();
        jdbc.sql("""
                        select u.id, coalesce(u.display_name, u.username),
                               (select t.name from team_membership tm join team t on t.id = tm.team_id
                                where tm.user_id = u.id order by t.name limit 1)
                        from app_user u""")
                .query(rs -> {
                    map.put((UUID) rs.getObject(1), new UserDisplay(rs.getString(2), rs.getString(3)));
                });
        return map;
    }

    private RatingDto toRatingDto(RatingRow r, UUID viewer, Map<UUID, UserDisplay> users) {
        String author = "Anonym";
        String team = null;
        if (!r.anonymous()) {
            UserDisplay ud = users.get(r.userId());
            if (ud != null) {
                author = ud.name();
                team = ud.teamName();
            }
        }
        return new RatingDto(r.id(), r.stars(), r.comment(), author, team, r.version(), r.createdAt(), r.userId().equals(viewer));
    }

    static int[] hareNiemeyerPercentages(int[] counts, int total) {
        int[] p = new int[counts.length];
        if (total == 0) return p;
        double[] rest = new double[counts.length];
        int sum = 0;
        for (int i = 0; i < counts.length; i++) {
            double exact = counts[i] * 100.0 / total;
            p[i] = (int) Math.floor(exact);
            rest[i] = exact - p[i];
            sum += p[i];
        }
        while (sum < 100) {
            int best = 0;
            for (int i = 1; i < rest.length; i++) {
                if (rest[i] > rest[best]) best = i;
            }
            p[best]++;
            rest[best] = -1;
            sum++;
        }
        return p;
    }

    private static double avgStars(List<RatingRow> rows) {
        if (rows.isEmpty()) return 0;
        double a = rows.stream().mapToInt(RatingRow::stars).average().orElse(0);
        return BigDecimal.valueOf(a).setScale(2, RoundingMode.HALF_UP).doubleValue();
    }

    private SkillCardDto toCardDto(
            SkillCandidateRow r,
            Map<UUID, Long> activations,
            Map<UUID, Long> likeCounts,
            Set<UUID> liked,
            Set<UUID> watched,
            Map<UUID, String> teamNames
    ) {
        SkillRef s = r.skill();
        return new SkillCardDto(
                s.id(),
                s.name(),
                r.lvTitle() != null && !r.lvTitle().isBlank() ? r.lvTitle() : s.name(),
                r.lvDescription(),
                s.categoryKey(),
                s.categoryLabel(),
                s.scopeLevel(),
                s.scopeKey(),
                s.scopeName(),
                s.ownerTeamId(),
                s.ownerTeamId() == null ? null : teamNames.get(s.ownerTeamId()),
                r.lvVersion(),
                s.status(),
                s.verified(),
                s.locked(),
                s.qualityScore(),
                s.ratingAvg(),
                s.ratingCount(),
                activations.getOrDefault(s.id(), 0L),
                likeCounts.getOrDefault(s.id(), 0L),
                liked.contains(s.id()),
                watched.contains(s.id()),
                r.lvPlatforms(),
                s.roles(),
                s.updatedAt()
        );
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

    private static final String SKILL_SELECT = """
            select s.id, s.tenant_id, s.name, s.scope_id, sc.level, sc.key, sc.name,
                   s.category_id, cat.key, cat.label, s.owner_team_id, s.tpr_item_id,
                   s.status, s.replaced_by_skill_id, s.locked, s.verified, s.quality_score,
                   s.rating_avg, s.rating_count, s.roles, s.created_at, s.updated_at
            """;

    private static final String SKILL_FROM = """
            from skill s
            join skill_scope sc on sc.id = s.scope_id
            join skill_category cat on cat.id = s.category_id
            """;

    private static final String VERSION_SELECT = """
            select v.id, v.skill_id, v.version, v.version_number, v.channel, v.state,
                   v.title, v.description, v.content_markdown, v.frontmatter::text, v.changelog,
                   v.content_sha256, v.bundle_ref, v.platforms, v.security_score, v.security_findings,
                   v.submission_id, v.tpr_version_id, v.published_by,
                   coalesce(u.display_name, u.username), v.published_at
            from skill_version v
            left join app_user u on u.id = v.published_by
            """;

    private SkillRef mapSkillRef(ResultSet rs, int rowNum) throws SQLException {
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

    private VersionRef mapVersionRef(ResultSet rs, int rowNum) throws SQLException {
        return new VersionRef(
                rs.getObject(1, UUID.class),
                rs.getObject(2, UUID.class),
                rs.getString(3),
                rs.getInt(4),
                rs.getString(5),
                rs.getString(6),
                rs.getString(7),
                rs.getString(8),
                rs.getString(9),
                rs.getString(10),
                rs.getString(11),
                rs.getString(12),
                rs.getString(13),
                readStrings(rs.getArray(14)),
                rs.getInt(15),
                rs.getString(16),
                rs.getObject(17, UUID.class),
                rs.getObject(18, UUID.class),
                rs.getObject(19, UUID.class),
                rs.getString(20),
                rs.getTimestamp(21).toInstant()
        );
    }

    private static List<String> readStrings(Array array) throws SQLException {
        if (array == null) return List.of();
        Object raw = array.getArray();
        if (raw instanceof String[] strings) return List.of(strings);
        if (raw instanceof Object[] objs) return Arrays.stream(objs).map(Object::toString).toList();
        return List.of();
    }

    private static SemVer safeSemVer(String v) {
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

    private static String guessMediaType(String fileName) {
        String lower = fileName.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".md")) return "text/markdown";
        if (lower.endsWith(".json")) return "application/json";
        if (lower.endsWith(".yml") || lower.endsWith(".yaml")) return "application/yaml";
        if (lower.endsWith(".sh")) return "text/x-shellscript";
        return "text/plain";
    }

    private static String sha256Hex(String content) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] bytes = md.digest((content == null ? "" : content).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(bytes);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
