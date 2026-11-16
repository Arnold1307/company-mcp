package de.papplic.ccr.governance;

import de.papplic.ccr.common.SemVer;
import de.papplic.ccr.common.VersionRange;
import de.papplic.ccr.skillcatalog.SkillCatalogModels.VersionRef;
import org.springframework.stereotype.Component;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;

@Component
public class VersionResolver {

    public Optional<VersionRef> resolve(List<VersionRef> versions, VersionRange range, boolean includePrerelease) {
        if (versions == null || versions.isEmpty()) return Optional.empty();
        return versions.stream()
                .filter(v -> "PUBLISHED".equals(v.state()))
                .filter(v -> range.matches(SemVer.parse(v.version()), includePrerelease))
                .max(Comparator.comparing(v -> SemVer.parse(v.version())));
    }

    public Optional<VersionRef> latestPublished(List<VersionRef> versions, boolean includePrerelease) {
        if (versions == null || versions.isEmpty()) return Optional.empty();
        return versions.stream()
                .filter(v -> "PUBLISHED".equals(v.state()))
                .filter(v -> includePrerelease || "STABLE".equals(v.channel()))
                .max(Comparator.comparing(v -> SemVer.parse(v.version())));
    }
}
