package de.papplic.ccr.governance;

import de.papplic.ccr.catalog.CatalogSyncService;
import de.papplic.ccr.catalog.VersionService;
import de.papplic.ccr.common.BadInputException;
import de.papplic.ccr.common.ConflictException;
import de.papplic.ccr.common.NotFoundException;
import de.papplic.ccr.common.SkillEnums.SkillStatus;
import de.papplic.ccr.common.TenantTx;
import de.papplic.ccr.common.events.GovernanceEvents.SkillVersionPublished;
import de.papplic.ccr.common.events.GovernanceEvents.SkillVersionRevoked;
import de.papplic.ccr.config.RBACAuthorizer;
import de.papplic.ccr.governance.GovernanceModels.*;
import de.papplic.ccr.governance.TarballPacker.PackedBundle;
import de.papplic.ccr.iam.Role;
import de.papplic.ccr.iam.TprPrincipal;
import de.papplic.ccr.org.OrgModels.CategoryDto;
import de.papplic.ccr.org.OrgModels.ScopeDto;
import de.papplic.ccr.org.OrgModels.ScopeLevel;
import de.papplic.ccr.org.OrgService;
import de.papplic.ccr.portal.dto.KanonSyncRequest;
import de.papplic.ccr.portal.dto.KanonSyncResponse;
import de.papplic.ccr.skillcatalog.SkillCatalogModels.*;
import de.papplic.ccr.skillcatalog.SkillCatalogService;
import de.papplic.ccr.skillcatalog.SkillVersionService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.yaml.snakeyaml.Yaml;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.*;

@Service
@RequiredArgsConstructor
@Slf4j
public class ReleaseService {

    private final SubmissionService submissions;
    private final SkillCatalogService catalogService;
    private final SkillVersionService versionService;
    private final CatalogSyncService catalogSyncService;
    private final VersionService tprVersionService;
    private final OrgService orgService;
    private final InternalBundleStore bundleStore;
    private final EvalAttestationGate evalGate;
    private final RBACAuthorizer rbac;
    private final JdbcClient jdbc;
    private final TenantTx tenantTx;
    private final ApplicationEventPublisher events;
    private final Clock clock;
    private final JsonMapper jsonMapper = JsonMapper.builder().build();

    public EvalAttestationResponse recordEvalAttestation(TprPrincipal principal, UUID submissionId, EvalAttestationRequest req) {
        rbac.requireAnyRole(principal, Role.SECURITY_CHAMPION, Role.SECURITY_TEAM, Role.CURATOR, Role.RELEASE_MANAGER, Role.ADMIN, Role.PLATFORM_ADMIN, Role.EDITOR);
        UUID tenantId = principal.tenantId();
        SubmissionView sub = submissions.get(tenantId, submissionId);
        PackedBundle packed = TarballPacker.pack(toFileRefs(sub.files()));
        return evalGate.record(tenantId, submissionId, req.datasetVersion(), req.passed(), packed.sha256(), principal.userId());
    }

    public PublishResultDto publishSubmission(TprPrincipal principal, UUID submissionId) {
        rbac.requireAnyRole(principal, Role.CURATOR, Role.RELEASE_MANAGER, Role.ADMIN, Role.PLATFORM_ADMIN, Role.EDITOR);

        UUID tenantId = principal.tenantId();
        SubmissionView sub = submissions.get(tenantId, submissionId);
        if (sub.state() != SubmissionState.APPROVED) {
            throw new ConflictException("Einreichung muss vor der Veröffentlichung im Status APPROVED sein (aktuell: " + sub.state() + ").");
        }

        String skillMd = sub.files().getOrDefault("SKILL.md", "");
        Map<String, Object> fm = parseFrontmatter(skillMd);

        List<SkillFileRef> fileRefs = toFileRefs(sub.files());
        PackedBundle packed = TarballPacker.pack(fileRefs);
        evalGate.requirePassingMatch(tenantId, submissionId, packed.sha256());

        String bundleRef = "sha256:" + packed.sha256();
        bundleStore.put(tenantId, bundleRef, packed.data(), packed.sha256());

        ScopeDto targetScope = orgService.getScope(tenantId, sub.targetScopeId());
        SkillRef skill = findOrCreateSkill(tenantId, sub, targetScope, principal.userId());

        if (sub.kind() == SubmissionKind.DEPRECATE) {
            catalogService.setStatus(tenantId, skill.id(), SkillStatus.DEPRECATED, null);
        }

        String title = stringVal(fm.get("title"), stringVal(fm.get("name"), skill.name()));
        String description = stringVal(fm.get("description"), "");
        List<String> platforms = extractPlatforms(fm);
        String frontmatterJson = toJson(fm);
        String changelog = sub.files().getOrDefault("CHANGELOG.md", "Veröffentlicht über " + sub.key());

        VersionRef publishedVersion = versionService.publishVersion(new PublishVersionCmd(
                tenantId,
                skill.id(),
                sub.proposedVersion(),
                title,
                description,
                skillMd,
                frontmatterJson,
                changelog,
                packed.sha256(),
                bundleRef,
                platforms,
                submissionId,
                principal.userId(),
                fileRefs
        ));

        QualityScore score = calculateScoreFromChecks(tenantId, submissionId);
        if (score != null) {
            catalogService.setQualityScore(tenantId, skill.id(), score.score());
        }
        if (targetScope.level() == ScopeLevel.COMPANY && (score == null || score.light() == TrafficLight.GREEN)) {
            catalogService.setFlags(tenantId, skill.id(), Boolean.TRUE, null);
        }

        submissions.markMerged(tenantId, submissionId);

        // Direct in-JVM sync to MCP runtime catalog (TprItem & TprItemVersion)
        // NOTE: CatalogSyncService.syncFromKanon verifies sha256 against SKILL.md content!
        KanonSyncResponse syncResponse = syncToMcpCatalog(tenantId, targetScope, skill, publishedVersion, skillMd);
        if (syncResponse != null && syncResponse.success()) {
            catalogService.linkTprReferences(
                    tenantId, skill.id(), publishedVersion.id(),
                    syncResponse.itemId(), syncResponse.versionId());
        }

        String publisherDisplay = orgService.userDisplayName(tenantId, principal.userId());
        events.publishEvent(new SkillVersionPublished(
                tenantId, publishedVersion.id(), skill.id(), skill.name(),
                publishedVersion.version(), principal.userId(), publisherDisplay, packed.sha256()));

        return new PublishResultDto(
                publishedVersion.id(),
                skill.id(),
                publishedVersion.version(),
                packed.sha256(),
                syncResponse != null ? syncResponse.itemId() : skill.tprItemId(),
                syncResponse != null ? syncResponse.versionId() : null
        );
    }

    public ImpactAnalysisDto impact(UUID tenantId, UUID versionId) {
        VersionRef v = versionService.versionById(tenantId, versionId);
        SkillRef skill = catalogService.getSkill(tenantId, v.skillId());
        return tenantTx.run(tenantId, () -> {
            List<Map<String, Object>> installs = jdbc.sql("""
                    select i.version_range, sc.level
                    from installation i
                    join skill_scope sc on sc.id = i.scope_id
                    where i.skill_id = ?""")
                    .param(skill.id()).query().listOfRows();

            long exact = 0;
            long range = 0;
            Map<String, Long> byScope = new LinkedHashMap<>();
            for (var row : installs) {
                String vr = (String) row.get("version_range");
                String level = (String) row.get("level");
                if (vr != null && (vr.startsWith("^") || vr.startsWith("~") || vr.contains("*"))) {
                    range++;
                } else {
                    exact++;
                }
                byScope.merge(level != null ? level : "UNKNOWN", 1L, Long::sum);
            }

            LocalDate since = LocalDate.now(clock.withZone(ZoneOffset.UTC)).minusDays(7);
            long recent = jdbc.sql("""
                    select coalesce(sum(activations), 0)
                    from skill_usage_daily
                    where skill_id = ? and version = ? and day >= ?""")
                    .params(skill.id(), v.version(), since).query(Long.class).single();

            return new ImpactAnalysisDto(
                    versionId, skill.name(), v.version(), installs.size(), exact, range, byScope, recent);
        });
    }

    public void revokeVersion(TprPrincipal principal, UUID versionId, RevokeRequest req) {
        rbac.requireAnyRole(principal, Role.CURATOR, Role.ADMIN, Role.PLATFORM_ADMIN, Role.SECURITY_CHAMPION, Role.SECURITY_TEAM);

        UUID tenantId = principal.tenantId();
        VersionRef v = versionService.versionById(tenantId, versionId);
        SkillRef skill = catalogService.getSkill(tenantId, v.skillId());

        UUID fixedByVersionId = null;
        if (req.fixedByVersion() != null && !req.fixedByVersion().isBlank()) {
            fixedByVersionId = versionService.version(tenantId, skill.id(), req.fixedByVersion().trim())
                    .map(VersionRef::id)
                    .orElseThrow(() -> new NotFoundException("Zielversion nicht gefunden: " + req.fixedByVersion()));
        }

        final UUID finalFixedId = fixedByVersionId;
        versionService.markVersionRevoked(tenantId, versionId);
        tenantTx.runVoid(principal, () -> jdbc.sql("""
                insert into revocation (id, tenant_id, version_id, reason, revoked_by, revoked_at, fixed_by_version_id)
                values (?, ?, ?, ?, ?, ?, ?)""")
                .params(UUID.randomUUID(), tenantId, versionId, req.reason().trim(),
                        principal.userId(), Timestamp.from(Instant.now(clock)), finalFixedId)
                .update());

        if (v.tprVersionId() != null) {
            try {
                tprVersionService.deprecate(tenantId, v.tprVersionId(), principal.userId());
            } catch (IllegalStateException e) {
                log.debug("TPR version {} already non-published on revoke: {}", v.tprVersionId(), e.getMessage());
            }
        }

        String revokerDisplay = orgService.userDisplayName(tenantId, principal.userId());
        events.publishEvent(new SkillVersionRevoked(
                tenantId, versionId, skill.id(), skill.name(), v.version(),
                principal.userId(), revokerDisplay, req.reason().trim(), req.fixedByVersion()));
    }

    public byte[] downloadBundle(UUID tenantId, UUID versionId) {
        VersionRef v = versionService.versionById(tenantId, versionId);
        if (v.bundleRef() != null) {
            Optional<byte[]> stored = bundleStore.get(tenantId, v.bundleRef());
            if (stored.isPresent()) return stored.get();
        }
        return TarballPacker.pack(versionService.files(tenantId, versionId)).data();
    }

    private SkillRef findOrCreateSkill(UUID tenantId, SubmissionView sub, ScopeDto targetScope, UUID publisherId) {
        Optional<SkillRef> existing = catalogService.findSkill(tenantId, sub.skillName(), sub.targetScopeId());
        if (existing.isPresent()) {
            return existing.get();
        }
        UUID categoryId = sub.categoryId();
        UUID ownerTeamId = null;
        if (categoryId == null) {
            List<CategoryDto> cats = orgService.listCategories(tenantId);
            if (cats.isEmpty()) {
                throw new NotFoundException("Keine Skill-Kategorie konfiguriert.");
            }
            categoryId = cats.getFirst().id();
            ownerTeamId = cats.getFirst().ownerTeamId();
        } else {
            ownerTeamId = orgService.getCategory(tenantId, categoryId).ownerTeamId();
        }
        return catalogService.createSkillRecord(tenantId, sub.skillName(), targetScope.id(),
                categoryId, ownerTeamId, sub.authorId() != null ? sub.authorId() : publisherId, List.of());
    }

    private KanonSyncResponse syncToMcpCatalog(UUID tenantId, ScopeDto scope, SkillRef skill, VersionRef version, String skillMd) {
        String scopeType = switch (scope.level()) {
            case PROJECT -> scope.projectId() != null ? "PROJECT" : "TENANT";
            case PERSONAL -> scope.ownerUserId() != null ? "USER" : "TENANT";
            case COMPANY -> "TENANT";
        };
        UUID scopeId = switch (scope.level()) {
            case PROJECT -> scope.projectId() != null ? scope.projectId() : tenantId;
            case PERSONAL -> scope.ownerUserId() != null ? scope.ownerUserId() : tenantId;
            case COMPANY -> tenantId;
        };

        KanonSyncRequest req = new KanonSyncRequest(
                skill.name(),
                version.title(),
                version.version(),
                version.description(),
                skillMd,
                "RESOURCE",
                scopeType,
                tenantId,
                scopeId,
                sha256Hex(skillMd)
        );
        return catalogSyncService.syncFromKanon(req);
    }

    private QualityScore calculateScoreFromChecks(UUID tenantId, UUID submissionId) {
        return tenantTx.run(tenantId, () -> {
            List<Map<String, Object>> rows = jdbc.sql("""
                    select cf.severity, cf.blocking
                    from check_finding cf
                    join check_run cr on cr.id = cf.check_run_id
                    where cr.submission_id = ?""")
                    .param(submissionId).query().listOfRows();
            if (rows.isEmpty()) return new QualityScore(100, TrafficLight.GREEN, 0, 0);
            int blocking = 0;
            int penalty = 0;
            for (var row : rows) {
                if (Boolean.TRUE.equals(row.get("blocking"))) blocking++;
                FindingSeverity sev = FindingSeverity.valueOf((String) row.get("severity"));
                penalty += switch (sev) {
                    case CRITICAL -> 40;
                    case HIGH -> 20;
                    case MEDIUM -> 10;
                    case LOW -> 3;
                    case INFO -> 0;
                };
            }
            int score = Math.max(0, 100 - penalty);
            TrafficLight light = blocking > 0 ? TrafficLight.RED : score >= 80 ? TrafficLight.GREEN : TrafficLight.YELLOW;
            return new QualityScore(score, light, blocking, rows.size());
        });
    }

    private static List<SkillFileRef> toFileRefs(Map<String, String> files) {
        List<SkillFileRef> list = new ArrayList<>();
        if (files == null) return list;
        files.forEach((path, content) -> {
            String safeContent = content != null ? content : "";
            String mt = path.toLowerCase(Locale.ROOT).endsWith(".md") ? "text/markdown" : "text/plain";
            list.add(new SkillFileRef(path, mt, null, safeContent.getBytes(StandardCharsets.UTF_8).length, safeContent));
        });
        return list;
    }

    static Map<String, Object> parseFrontmatter(String content) {
        if (content == null) return Map.of();
        String stripped = content.stripLeading();
        if (!stripped.startsWith("---")) return Map.of();
        String[] lines = stripped.split("\\r?\\n", -1);
        if (!lines[0].trim().equals("---")) return Map.of();
        int closing = -1;
        for (int i = 1; i < lines.length; i++) {
            if (lines[i].trim().equals("---")) {
                closing = i;
                break;
            }
        }
        if (closing == -1) {
            throw new BadInputException("FRONTMATTER_INVALID",
                    "YAML-Frontmatter in SKILL.md ist nicht abgeschlossen (schließendes '---' fehlt).");
        }
        StringBuilder yaml = new StringBuilder();
        for (int i = 1; i < closing; i++) yaml.append(lines[i]).append('\n');
        Object parsed;
        try {
            parsed = new Yaml().load(yaml.toString());
        } catch (Exception ex) {
            throw new BadInputException("FRONTMATTER_INVALID",
                    "YAML-Frontmatter in SKILL.md ist fehlerhaft: " + ex.getMessage());
        }
        if (parsed == null) {
            return Map.of();
        }
        if (parsed instanceof Map<?, ?> map) {
            Map<String, Object> clean = new LinkedHashMap<>();
            map.forEach((k, v) -> clean.put(String.valueOf(k), v));
            return clean;
        }
        throw new BadInputException("FRONTMATTER_INVALID",
                "YAML-Frontmatter in SKILL.md muss ein Schlüssel-Wert-Objekt sein.");
    }

    private static String stringVal(Object val, String fallback) {
        if (val == null) return fallback;
        String s = val.toString().trim();
        return s.isEmpty() ? fallback : s;
    }

    private static List<String> extractPlatforms(Map<String, Object> fm) {
        Object p = fm.get("platforms");
        if (p instanceof List<?> list) {
            return list.stream().map(Object::toString).toList();
        }
        return List.of("claude-code", "cursor");
    }

    private String toJson(Map<String, Object> map) {
        try {
            return jsonMapper.writeValueAsString(map);
        } catch (Exception e) {
            log.warn("Release metadata could not be serialized and was stored as an empty object: {}", e.getMessage());
            return "{}";
        }
    }

    private static String sha256Hex(String content) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(md.digest((content == null ? "" : content).getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
