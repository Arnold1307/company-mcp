package de.adesso.ccr.resolution;

import de.adesso.ccr.catalog.Enforcement;
import de.adesso.ccr.catalog.ItemType;
import de.adesso.ccr.iam.ScopeType;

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
