package de.papplic.ccr.governance;

import de.papplic.ccr.common.ConflictException;
import de.papplic.ccr.common.NotFoundException;
import de.papplic.ccr.common.SemVer;
import de.papplic.ccr.common.SkillEnums.ChangeKind;
import de.papplic.ccr.common.TenantTx;
import de.papplic.ccr.common.VersionRange;
import de.papplic.ccr.common.events.GovernanceEvents.SkillAdopted;
import de.papplic.ccr.governance.GovernanceModels.*;
import de.papplic.ccr.iam.Role;
import de.papplic.ccr.iam.TprPrincipal;
import de.papplic.ccr.iam.exception.ForbiddenException;
import de.papplic.ccr.org.OrgModels.ScopeDto;
import de.papplic.ccr.org.OrgModels.ScopeLevel;
import de.papplic.ccr.org.OrgService;
import de.papplic.ccr.skillcatalog.SkillCatalogModels.SkillRef;
import de.papplic.ccr.skillcatalog.SkillCatalogModels.VersionRef;
import de.papplic.ccr.skillcatalog.SkillCatalogService;
import de.papplic.ccr.skillcatalog.SkillVersionService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.*;

@Service
@Slf4j
@RequiredArgsConstructor
public class InstallationService {

    private static final int DEFAULT_CONTEXT_BUDGET_LIMIT_TOKENS = 8000;

    private final JdbcClient jdbc;
    private final TenantTx tenantTx;
    private final OrgService orgService;
    private final SkillCatalogService catalogService;
    private final SkillVersionService versionService;
    private final VersionResolver versionResolver;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    @Value("${kanon.public-url:http://localhost:8080}")
    private String publicUrl;

    public List<InstalledSkillDto> listForScope(TprPrincipal principal, String scopeKey) {
        UUID tenantId = principal.tenantId();
        ScopeDto scope = orgService.getScopeByKey(tenantId, scopeKey);
        ensureScopeReadable(tenantId, principal.userId(), scope);
        return listForScopeInternal(tenantId, scope.id());
    }

    public InstalledSkillDto install(TprPrincipal principal, String scopeKey, UUID skillId, String versionRangeRaw, String source) {
        UUID tenantId = principal.tenantId();
        ScopeDto scope = orgService.getScopeByKey(tenantId, scopeKey);
        ensureScopeWritable(tenantId, principal.userId(), scope);

        SkillRef skill = catalogService.getSkill(tenantId, skillId);
        List<VersionRef> versions = versionService.versions(tenantId, skillId);

        VersionRange range;
        VersionRef resolved;
        if (versionRangeRaw != null && !versionRangeRaw.isBlank()) {
            range = VersionRange.parse(versionRangeRaw);
            resolved = versionResolver.resolve(versions, range, true)
                    .orElseThrow(() -> new NotFoundException("Keine veröffentlichte Version passend zu Bereich: " + versionRangeRaw));
        } else {
            resolved = versionResolver.latestPublished(versions, false)
                    .or(() -> versionResolver.latestPublished(versions, true))
                    .orElseThrow(() -> new NotFoundException("Skill hat keine veröffentlichte Version."));
            range = VersionRange.caretOf(SemVer.parse(resolved.version()));
        }

        UUID instId = tenantTx.run(principal, () -> {
            Optional<UUID> existing = jdbc.sql("select id from installation where scope_id = ? and skill_id = ?")
                    .params(scope.id(), skillId).query(UUID.class).optional();
            Timestamp now = Timestamp.from(Instant.now(clock));
            if (existing.isPresent()) {
                jdbc.sql("""
                        update installation
                        set version_range = ?, resolved_version_id = ?, source = ?, installed_by = ?, installed_at = ?, version = version + 1
                        where id = ?""")
                        .params(range.toString(), resolved.id(), normalizeSource(source), principal.userId(), now, existing.get())
                        .update();
                return existing.get();
            } else {
                UUID newId = UUID.randomUUID();
                jdbc.sql("""
                        insert into installation (id, tenant_id, scope_id, skill_id, version_range, resolved_version_id, source, installed_by, installed_at)
                        values (?, ?, ?, ?, ?, ?, ?, ?, ?)""")
                        .params(newId, tenantId, scope.id(), skillId, range.toString(), resolved.id(),
                                normalizeSource(source), principal.userId(), now)
                        .update();
                return newId;
            }
        });

        List<UUID> teams = orgService.teamIdsOfUser(tenantId, principal.userId());
        UUID teamId = teams.isEmpty() ? null : teams.getFirst();
        catalogService.recordUsage(tenantId, skillId, resolved.version(),
                LocalDate.now(clock.withZone(ZoneOffset.UTC)), teamId, 0, 1);

        events.publishEvent(new SkillAdopted(
                tenantId, skillId, skill.name(), resolved.version(), range.toString(),
                scope.id(), teamId, principal.userId(), orgService.userDisplayName(tenantId, principal.userId())));

        return listForScopeInternal(tenantId, scope.id()).stream()
                .filter(i -> i.id().equals(instId))
                .findFirst()
                .orElseThrow();
    }

    public InstalledSkillDto updateRange(TprPrincipal principal, UUID installationId, String newRangeRaw) {
        UUID tenantId = principal.tenantId();
        VersionRange range = VersionRange.parse(newRangeRaw);

        UUID scopeId = tenantTx.run(principal, () -> {
            Map<String, Object> row = jdbc.sql("select scope_id, skill_id from installation where id = ?")
                    .param(installationId).query().listOfRows().stream().findFirst()
                    .orElseThrow(() -> new NotFoundException("Installation nicht gefunden: " + installationId));
            UUID scId = (UUID) row.get("scope_id");
            UUID skId = (UUID) row.get("skill_id");
            ScopeDto scope = orgService.getScope(tenantId, scId);
            ensureScopeWritable(tenantId, principal.userId(), scope);

            VersionRef resolved = versionResolver.resolve(versionService.versions(tenantId, skId), range, true)
                    .orElseThrow(() -> new NotFoundException("Keine veröffentlichte Version passend zu: " + newRangeRaw));

            jdbc.sql("update installation set version_range = ?, resolved_version_id = ?, version = version + 1 where id = ?")
                    .params(range.toString(), resolved.id(), installationId).update();
            return scId;
        });

        return listForScopeInternal(tenantId, scopeId).stream()
                .filter(i -> i.id().equals(installationId))
                .findFirst()
                .orElseThrow();
    }

    public void uninstall(TprPrincipal principal, UUID installationId) {
        UUID tenantId = principal.tenantId();
        tenantTx.runVoid(principal, () -> {
            UUID scopeId = jdbc.sql("select scope_id from installation where id = ?")
                    .param(installationId).query(UUID.class).optional()
                    .orElseThrow(() -> new NotFoundException("Installation nicht gefunden: " + installationId));
            ScopeDto scope = orgService.getScope(tenantId, scopeId);
            ensureScopeWritable(tenantId, principal.userId(), scope);
            jdbc.sql("delete from installation where id = ?").param(installationId).update();
        });
    }

    public ProjectUpdatesDto checkUpdates(TprPrincipal principal, String scopeKey) {
        UUID tenantId = principal.tenantId();
        ScopeDto scope = orgService.getScopeByKey(tenantId, scopeKey);
        ensureScopeReadable(tenantId, principal.userId(), scope);

        List<InstalledSkillDto> installed = listForScopeInternal(tenantId, scope.id());
        List<SkillUpdateItemDto> items = new ArrayList<>();
        int updates = 0;
        int revoked = 0;

        for (InstalledSkillDto inst : installed) {
            if (inst.isRevoked()) revoked++;
            boolean hasUpdate = inst.hasUpdate();
            if (hasUpdate) updates++;

            String updateType = "NONE";
            if (hasUpdate && inst.resolvedVersion() != null && inst.latestCompatibleVersion() != null) {
                ChangeKind kind = SemVer.kindOfChange(
                        SemVer.parse(inst.resolvedVersion()), SemVer.parse(inst.latestCompatibleVersion()));
                updateType = kind.name();
            }
            items.add(new SkillUpdateItemDto(
                    inst.id(), inst.skillId(), inst.skillName(), inst.resolvedVersion(),
                    inst.latestCompatibleVersion(), updateType, inst.isRevoked(), inst.fixedByVersion()));
        }
        return new ProjectUpdatesDto(installed.size(), updates, revoked, items);
    }

    public InstalledSkillDto upgradeSingle(TprPrincipal principal, UUID installationId) {
        UUID tenantId = principal.tenantId();
        UUID scopeId = tenantTx.run(principal, () -> {
            Map<String, Object> row = jdbc.sql("select scope_id, skill_id, version_range from installation where id = ?")
                    .param(installationId).query().listOfRows().stream().findFirst()
                    .orElseThrow(() -> new NotFoundException("Installation nicht gefunden: " + installationId));
            UUID scId = (UUID) row.get("scope_id");
            UUID skId = (UUID) row.get("skill_id");
            String rangeRaw = (String) row.get("version_range");
            ScopeDto scope = orgService.getScope(tenantId, scId);
            ensureScopeWritable(tenantId, principal.userId(), scope);

            VersionRange range = VersionRange.parse(rangeRaw);
            VersionRef latest = versionResolver.resolve(versionService.versions(tenantId, skId), range, false)
                    .or(() -> versionResolver.latestPublished(versionService.versions(tenantId, skId), false))
                    .orElseThrow(() -> new ConflictException("Keine kompatible neuere Version verfügbar."));

            jdbc.sql("update installation set resolved_version_id = ?, version = version + 1 where id = ?")
                    .params(latest.id(), installationId).update();
            return scId;
        });
        return listForScopeInternal(tenantId, scopeId).stream()
                .filter(i -> i.id().equals(installationId))
                .findFirst()
                .orElseThrow();
    }

    public List<InstalledSkillDto> upgradeAll(TprPrincipal principal, String scopeKey) {
        List<InstalledSkillDto> current = listForScope(principal, scopeKey);
        for (InstalledSkillDto item : current) {
            if (item.hasUpdate() || item.isRevoked()) {
                try {
                    upgradeSingle(principal, item.id());
                } catch (Exception ex) {
                    log.warn("Upgrade of installation {} skipped in upgradeAll: {}", item.id(), ex.getMessage());
                }
            }
        }
        return listForScope(principal, scopeKey);
    }

    public ManifestPreviewDto manifest(TprPrincipal principal, String scopeKey) {
        UUID tenantId = principal.tenantId();
        ScopeDto scope = orgService.getScopeByKey(tenantId, scopeKey);
        ensureScopeReadable(tenantId, principal.userId(), scope);

        List<InstalledSkillDto> installed = listForScopeInternal(tenantId, scope.id());
        StringBuilder yaml = new StringBuilder("# kanon.yaml – generiert für Scope ").append(scope.key()).append("\n");
        yaml.append("scope: ").append(scope.key()).append("\nskills:\n");
        StringBuilder lock = new StringBuilder("# kanon.lock.yaml\nversion: 1\nskills:\n");

        for (InstalledSkillDto item : installed) {
            yaml.append("  ").append(item.skillName()).append(": \"").append(item.versionRange()).append("\"\n");
            lock.append("  ").append(item.skillName()).append(":\n");
            lock.append("    version: \"").append(item.resolvedVersion() != null ? item.resolvedVersion() : "").append("\"\n");
            lock.append("    channel: \"").append(item.channel() != null ? item.channel() : "STABLE").append("\"\n");
            lock.append("    source: \"").append(item.source()).append("\"\n");
        }
        return new ManifestPreviewDto(yaml.toString(), lock.toString());
    }

    public ContextBudgetDto contextBudget(TprPrincipal principal, String scopeKey) {
        UUID tenantId = principal.tenantId();
        ScopeDto scope = orgService.getScopeByKey(tenantId, scopeKey);
        ensureScopeReadable(tenantId, principal.userId(), scope);

        List<InstalledSkillDto> installed = listForScopeInternal(tenantId, scope.id());
        List<SkillBudgetItemDto> items = new ArrayList<>();
        int totalTokens = 0;

        for (InstalledSkillDto inst : installed) {
            int descLen = 0;
            if (inst.resolvedVersion() != null) {
                Optional<VersionRef> ver = versionService.version(tenantId, inst.skillId(), inst.resolvedVersion());
                if (ver.isPresent() && ver.get().description() != null) {
                    descLen = ver.get().description().length();
                }
            }
            int est = Math.max(10, (descLen + 3) / 4);
            totalTokens += est;
            items.add(new SkillBudgetItemDto(inst.skillName(), inst.resolvedVersion(), descLen, est));
        }

        return new ContextBudgetDto(
                items.size(),
                totalTokens,
                DEFAULT_CONTEXT_BUDGET_LIMIT_TOKENS,
                totalTokens > DEFAULT_CONTEXT_BUDGET_LIMIT_TOKENS,
                items);
    }

    public McpConfigDto mcpConfig(TprPrincipal principal, String scopeKey) {
        ScopeDto scope = orgService.getScopeByKey(principal.tenantId(), scopeKey);
        ensureScopeReadable(principal.tenantId(), principal.userId(), scope);
        String base = publicUrl.endsWith("/") ? publicUrl.substring(0, publicUrl.length() - 1) : publicUrl;
        String mcpUrl = base + "/mcp";
        String snippet = """
                {
                  "mcpServers": {
                    "company-mcp": {
                      "type": "streamable-http",
                      "url": "%s",
                      "headers": {
                        "Authorization": "Bearer <DEIN_PAT_TOKEN>",
                        "X-Scope-Key": "%s"
                      }
                    }
                  }
                }""".formatted(mcpUrl, scope.key());
        return new McpConfigDto(scope.key(), mcpUrl, snippet);
    }

    private List<InstalledSkillDto> listForScopeInternal(UUID tenantId, UUID scopeId) {
        return tenantTx.run(tenantId, () -> {
            List<Map<String, Object>> rows = jdbc.sql("""
                    select i.id, i.skill_id, s.name as skill_name, cat.label as category_label,
                           i.version_range, i.resolved_version_id, i.installed_at, i.source
                    from installation i
                    join skill s on s.id = i.skill_id
                    join skill_category cat on cat.id = s.category_id
                    where i.scope_id = ?
                    order by s.name""")
                    .param(scopeId).query().listOfRows();

            List<InstalledSkillDto> out = new ArrayList<>(rows.size());
            for (var row : rows) {
                UUID id = (UUID) row.get("id");
                UUID skillId = (UUID) row.get("skill_id");
                String skillName = (String) row.get("skill_name");
                String category = (String) row.get("category_label");
                String versionRange = (String) row.get("version_range");
                UUID resolvedId = (UUID) row.get("resolved_version_id");
                Instant installedAt = ((Timestamp) row.get("installed_at")).toInstant();
                String source = (String) row.get("source");

                List<VersionRef> versions = versionService.versions(tenantId, skillId);
                VersionRef resolvedVer = resolvedId == null ? null
                        : versions.stream().filter(v -> v.id().equals(resolvedId)).findFirst().orElse(null);

                boolean isRevoked = resolvedVer != null && "REVOKED".equals(resolvedVer.state());
                String fixedByVersion = null;
                if (isRevoked) {
                    fixedByVersion = jdbc.sql("""
                            select fv.version from revocation r
                            join skill_version fv on fv.id = r.fixed_by_version_id
                            where r.version_id = ?
                            order by r.revoked_at desc limit 1""")
                            .param(resolvedId).query(String.class).optional().orElse(null);
                }

                VersionRange parsedRange = VersionRange.parse(versionRange);
                Optional<VersionRef> latestCompatible = versionResolver.resolve(versions, parsedRange, false)
                        .or(() -> versionResolver.latestPublished(versions, false));

                boolean hasUpdate = false;
                String latestVerStr = null;
                if (latestCompatible.isPresent()) {
                    latestVerStr = latestCompatible.get().version();
                    if (resolvedVer != null) {
                        hasUpdate = SemVer.parse(latestVerStr).compareTo(SemVer.parse(resolvedVer.version())) > 0;
                    }
                }

                out.add(new InstalledSkillDto(
                        id,
                        skillId,
                        skillName,
                        category,
                        versionRange,
                        resolvedVer != null ? resolvedVer.version() : null,
                        resolvedVer != null ? resolvedVer.channel() : "STABLE",
                        isRevoked,
                        fixedByVersion,
                        hasUpdate,
                        latestVerStr,
                        installedAt,
                        source));
            }
            return out;
        });
    }

    private void ensureScopeReadable(UUID tenantId, UUID userId, ScopeDto scope) {
        if (scope.level() == ScopeLevel.COMPANY) return;
        if (scope.level() == ScopeLevel.PERSONAL && userId.equals(scope.ownerUserId())) return;
        if (orgService.isScopeMember(tenantId, userId, scope.id())) return;
        Set<Role> roles = orgService.userRoles(tenantId, userId);
        if (roles.contains(Role.ADMIN) || roles.contains(Role.PLATFORM_ADMIN)) return;
        throw new ForbiddenException("Kein Lesezugriff auf Scope: " + scope.key());
    }

    private void ensureScopeWritable(UUID tenantId, UUID userId, ScopeDto scope) {
        if (scope.level() == ScopeLevel.PERSONAL && userId.equals(scope.ownerUserId())) return;
        Set<Role> roles = orgService.userRoles(tenantId, userId);
        if (roles.contains(Role.ADMIN) || roles.contains(Role.PLATFORM_ADMIN) || roles.contains(Role.CURATOR)) return;
        if (scope.level() == ScopeLevel.PROJECT && orgService.isScopeMember(tenantId, userId, scope.id())) return;
        throw new ForbiddenException("Keine Schreibberechtigung für Scope: " + scope.key());
    }

    private static String normalizeSource(String source) {
        if (source == null) return "PORTAL";
        String up = source.trim().toUpperCase(Locale.ROOT);
        return ("MCP".equals(up) || "CLI".equals(up)) ? up : "PORTAL";
    }
}
