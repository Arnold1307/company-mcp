package de.papplic.ccr.resolution;

import de.papplic.ccr.catalog.Enforcement;
import de.papplic.ccr.catalog.ItemType;
import de.papplic.ccr.iam.ScopeType;

import java.util.UUID;

public record ResolvedItem(
        UUID itemId,
        String name,
        String displayName,
        ItemType type,
        ScopeType scopeType,
        Enforcement enforcement,
        String content,
        String contentType,
        String versionNumber,
        UUID versionId
) {
}
