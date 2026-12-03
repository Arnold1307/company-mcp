package de.papplic.ccr.skillcatalog;

import de.papplic.ccr.common.TenantTx;
import de.papplic.ccr.iam.TprPrincipal;
import de.papplic.ccr.org.OrgModels.CategoryDto;
import de.papplic.ccr.org.OrgService;
import de.papplic.ccr.skillcatalog.SkillCatalogModels.*;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Catalog search: filtered and paged listing, facets, relevance (hybrid FTS + semantic RRF) and
 * trend scores. Moved out of {@link SkillCatalogService}; behaviour is pinned by
 * {@code SkillSearchCharacterizationTest}.
 */
@Service
@RequiredArgsConstructor
public class SkillSearchService {

    private static final int RRF_K = 60;
    private static final int TREND_MIN_BASELINE = 5;

    private final JdbcClient jdbc;
    private final TenantTx tenantTx;
    private final OrgService orgService;
    private final SemanticEmbeddingIndexer embeddingIndexer;
    private final Clock clock;
    private final SkillCatalogService catalog;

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
            Map<UUID, String> teamNames = catalog.teamNamesInTx();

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
                Optional<SkillRef> opt = catalog.findSkillInTx(entry.getKey());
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

    private record SkillCandidateRow(SkillRef skill, String lvVersion, String lvTitle, String lvDescription, List<String> lvPlatforms) {}

    private List<SkillCandidateRow> candidatesInTx(UUID tenantId, UUID userId, SearchCriteria c) {
        Set<UUID> visible = orgService.visibleScopeIds(tenantId, userId);
        if (visible.isEmpty()) return List.of();

        StringBuilder sql = new StringBuilder(SkillCatalogService.SKILL_SELECT + """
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
                catalog.mapSkillRef(rs, i),
                rs.getString("lv_version"),
                rs.getString("lv_title"),
                rs.getString("lv_description"),
                SkillCatalogService.readStrings(rs.getArray("lv_platforms"))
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
}
