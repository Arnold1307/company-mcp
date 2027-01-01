package de.papplic.ccr.skillcatalog;

import de.papplic.ccr.common.NotFoundException;
import de.papplic.ccr.common.RuleViolationException;
import de.papplic.ccr.common.SemVer;
import de.papplic.ccr.common.SkillName;
import de.papplic.ccr.common.TenantTx;
import de.papplic.ccr.common.VersionRange;
import de.papplic.ccr.iam.TprPrincipal;
import de.papplic.ccr.org.OrgModels.CategoryDto;
import de.papplic.ccr.org.OrgModels.ScopeDto;
import de.papplic.ccr.org.OrgModels.ScopeLevel;
import de.papplic.ccr.org.OrgService;
import de.papplic.ccr.skillcatalog.SkillCatalogModels.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.*;

/**
 * Publishing, immutable versions, range resolution, files and revocation of catalog skills.
 * Split out of {@link SkillCatalogService}; behaviour is pinned by
 * {@code SkillCatalogCharacterizationTest} and {@code SkillCatalogVersionCharacterizationTest}.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class SkillVersionService {

    private final JdbcClient jdbc;
    private final TenantTx tenantTx;
    private final OrgService orgService;
    private final SemanticEmbeddingIndexer embeddingIndexer;
    private final SkillBundleService bundleService;
    private final SkillCatalogService catalog;
    private final DirectPublishGate directPublishGate;
    private final Clock clock;

    public List<VersionRef> versions(UUID tenantId, UUID skillId) {
        return tenantTx.run(tenantId, () -> jdbc.sql(VERSION_SELECT + " where v.skill_id = ?")
                .param(skillId).query(SkillVersionService::mapVersionRef).list().stream()
                .sorted(Comparator.comparing((VersionRef v) -> SkillCatalogService.safeSemVer(v.version())).reversed()
                        .thenComparing(VersionRef::versionNumber, Comparator.reverseOrder()))
                .toList());
    }

    public Optional<VersionRef> version(UUID tenantId, UUID skillId, String version) {
        SemVer parsed = SemVer.parse(version);
        return versions(tenantId, skillId).stream()
                .filter(v -> SkillCatalogService.safeSemVer(v.version()).equals(parsed))
                .findFirst();
    }

    public VersionRef versionById(UUID tenantId, UUID versionId) {
        return tenantTx.run(tenantId, () -> jdbc.sql(VERSION_SELECT + " where v.id = ?")
                .param(versionId).query(SkillVersionService::mapVersionRef).optional()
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
                .filter(v -> range.matches(SkillCatalogService.safeSemVer(v.version()), includeBeta))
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

    /** Publishes into the owner's personal scope without a review. Shared scopes go through {@link SkillPublisher}. */
    public SkillDetailDto createPersonalSkill(TprPrincipal principal, CreateSkillRequest req) {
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
        ScopeDto targetScope = orgService.getScope(tenantId, targetScopeId);
        if (targetScope.level() != ScopeLevel.PERSONAL) {
            throw new RuleViolationException("SUBMISSION_REQUIRED",
                    "Skills für gemeinsame Bereiche brauchen eine Einreichung und die Freigabe einer zweiten Person.");
        }
        orgService.requireTargetScopeAccess(tenantId, principal.userId(), targetScope);

        String title = (req.title() != null && !req.title().isBlank()) ? req.title().trim() : slug;
        String description = req.description() != null ? req.description().trim() : "";
        var bundle = bundleService.createBundle(slug, description, req.contentMarkdown(), companionFiles);
        String skillMd = bundle.files().get("SKILL.md");

        directPublishGate.requireNoBlockingFindings(bundle.files());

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

        return catalog.detail(principal, slug, null, null);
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
            SkillRef skill = catalog.findSkillInTx(cmd.skillId())
                    .orElseThrow(() -> new NotFoundException("Skill not found: " + cmd.skillId()));
            List<VersionRef> existing = jdbc.sql(VERSION_SELECT + " where v.skill_id = ?")
                    .param(cmd.skillId()).query(SkillVersionService::mapVersionRef).list();

            Optional<VersionRef> max = existing.stream()
                    .max(Comparator.comparing(v -> SkillCatalogService.safeSemVer(v.version())));
            if (max.isPresent()) {
                SemVer maxVer = SkillCatalogService.safeSemVer(max.get().version());
                int cmp = parsed.compareTo(maxVer);
                if (cmp == 0 || existing.stream().anyMatch(v -> SkillCatalogService.safeSemVer(v.version()).equals(parsed))) {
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

            return jdbc.sql(VERSION_SELECT + " where v.id = ?").param(versionId).query(SkillVersionService::mapVersionRef).single();
        });

        try {
            embeddingIndexer.indexVersion(cmd.tenantId(), created.id());
        } catch (RuntimeException ex) {
            log.warn("Non-fatal embedding indexing failure for version {}: {}", created.id(), ex.getMessage());
        }
        return created;
    }

    public void markVersionRevoked(UUID tenantId, UUID versionId) {
        tenantTx.runVoid(tenantId, () -> jdbc.sql(
                "update skill_version set state = 'REVOKED' where id = ? and state = 'PUBLISHED'")
                .param(versionId).update());
    }

    static final String VERSION_SELECT = """
            select v.id, v.skill_id, v.version, v.version_number, v.channel, v.state,
                   v.title, v.description, v.content_markdown, v.frontmatter::text, v.changelog,
                   v.content_sha256, v.bundle_ref, v.platforms, v.security_score, v.security_findings,
                   v.submission_id, v.tpr_version_id, v.published_by,
                   coalesce(u.display_name, u.username), v.published_at
            from skill_version v
            left join app_user u on u.id = v.published_by
            """;

    static VersionRef mapVersionRef(ResultSet rs, int rowNum) throws SQLException {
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
                SkillCatalogService.readStrings(rs.getArray(14)),
                rs.getInt(15),
                rs.getString(16),
                rs.getObject(17, UUID.class),
                rs.getObject(18, UUID.class),
                rs.getObject(19, UUID.class),
                rs.getString(20),
                rs.getTimestamp(21).toInstant()
        );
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
