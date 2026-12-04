package de.papplic.ccr.skillcatalog;

import de.papplic.ccr.common.BadInputException;
import de.papplic.ccr.common.LineDiff;
import de.papplic.ccr.common.NotFoundException;
import de.papplic.ccr.common.SemVer;
import de.papplic.ccr.common.TenantTx;
import de.papplic.ccr.iam.TprPrincipal;
import de.papplic.ccr.skillcatalog.SkillCatalogModels.*;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

import java.util.*;

/**
 * Files of a skill version, the diff between two versions and the ZIP export. Moved out of
 * {@link SkillCatalogService}; behaviour is pinned by {@code SkillCatalogCharacterizationTest}
 * and {@code SkillCatalogVersionCharacterizationTest}.
 */
@Service
@RequiredArgsConstructor
public class SkillFileService {

    private final JdbcClient jdbc;
    private final TenantTx tenantTx;
    private final SkillBundleService bundleService;
    private final SkillCatalogService catalog;
    private final SkillVersionService versions;

    public List<FileDto> listFiles(TprPrincipal principal, String name, String scopeKey, String versionParam) {
        SkillRef skill = catalog.resolveVisibleOrThrow(principal, name, scopeKey);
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
        SkillRef skill = catalog.resolveVisibleOrThrow(principal, name, scopeKey);
        VersionRef v = findVersionOrNotFound(principal.tenantId(), skill.id(), versionParam);
        return versions.files(principal.tenantId(), v.id()).stream()
                .filter(f -> f.path().equals(path))
                .findFirst()
                .map(f -> new FileContentDto(f.path(), f.mediaType(), f.content()))
                .orElseThrow(() -> new NotFoundException("Diese Datei gibt es in der Version nicht."));
    }

    public DiffDto diff(TprPrincipal principal, String name, String scopeKey, String from, String to) {
        SkillRef skill = catalog.resolveVisibleOrThrow(principal, name, scopeKey);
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

    public byte[] exportSkillZip(TprPrincipal principal, String name, String scopeKey, String versionParam) {
        SkillRef skill = catalog.resolveVisibleOrThrow(principal, name, scopeKey);
        VersionRef v = versionParam != null && !versionParam.isBlank()
                ? findVersionOrNotFound(principal.tenantId(), skill.id(), versionParam)
                : versions.latestPublished(principal.tenantId(), skill.id(), true)
                        .orElseThrow(() -> new NotFoundException("Keine veröffentlichte Version gefunden."));
        List<SkillFileRef> fileList = versions.files(principal.tenantId(), v.id());
        Map<String, String> map = new LinkedHashMap<>();
        for (SkillFileRef f : fileList) {
            map.put(f.path(), f.content() != null ? f.content() : "");
        }
        return bundleService.createZip(new SkillBundleService.SkillBundle(map));
    }

    private VersionRef findVersionOrNotFound(UUID tenantId, UUID skillId, String versionParam) {
        try {
            SemVer parsed = SemVer.parse(versionParam);
            return versions.versions(tenantId, skillId).stream()
                    .filter(v -> SkillCatalogService.safeSemVer(v.version()).equals(parsed))
                    .findFirst()
                    .orElseThrow(() -> new NotFoundException("Diese Version gibt es nicht: " + versionParam));
        } catch (BadInputException e) {
            throw new NotFoundException("Diese Version gibt es nicht: " + versionParam);
        }
    }

    private Map<String, String> fileMap(UUID tenantId, UUID versionId) {
        Map<String, String> m = new HashMap<>();
        for (SkillFileRef f : versions.files(tenantId, versionId)) {
            m.put(f.path(), f.content() == null ? "" : f.content());
        }
        return m;
    }
}
