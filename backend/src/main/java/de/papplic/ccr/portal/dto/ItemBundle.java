package de.papplic.ccr.portal.dto;

import de.papplic.ccr.catalog.Channel;
import de.papplic.ccr.catalog.ContentType;
import de.papplic.ccr.catalog.ItemType;
import de.papplic.ccr.catalog.Lifecycle;
import de.papplic.ccr.iam.ScopeType;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record ItemBundle(String formatVersion, Instant exportedAt, ItemData item, List<VersionData> versions) {
    public record ItemData(String name, String displayName, String description, ItemType type,
                           ScopeType scopeType, UUID scopeId) {}
    public record VersionData(String versionNumber, Channel channel, Lifecycle lifecycle,
                              ContentType contentType, String content) {}
}
