package de.papplic.ccr.catalog;

import de.papplic.ccr.iam.ScopeType;
import de.papplic.ccr.iam.TenantContext;
import de.papplic.ccr.portal.dto.KanonSyncRequest;
import de.papplic.ccr.portal.dto.KanonSyncResponse;
import de.papplic.ccr.resolution.ResolutionCache;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Slf4j
public class CatalogSyncService {

    public static final UUID DEFAULT_TENANT_ID = UUID.fromString("a1a1a1a1-0000-4000-8000-000000000001");
    public static final UUID SYSTEM_USER_ID = UUID.fromString("c3c3c3c3-0000-4000-8000-000000000001");

    private final TprItemRepository itemRepo;
    private final TprItemVersionRepository versionRepo;
    private final VersionService versionService;
    private final TenantContext tenantContext;
    private final ResolutionCache cache;

    @Transactional
    public KanonSyncResponse syncFromKanon(KanonSyncRequest req) {
        UUID tenantId = req.tenantId() != null ? req.tenantId() : DEFAULT_TENANT_ID;
        ScopeType scopeType = parseScopeType(req.scopeType());
        UUID scopeId = req.scopeId() != null ? req.scopeId() : tenantId;
        ItemType itemType = parseItemType(req.itemType());

        String name = req.skillName().trim();
        String displayName = (req.displayName() != null && !req.displayName().isBlank())
                ? req.displayName().trim()
                : name;
        String description = req.description() != null ? req.description() : "";
        String versionNumber = req.version().trim();
        String content = req.content() != null ? req.content() : "";

        tenantContext.activate(tenantId);

        // 1. Find or create TprItem
        Optional<TprItem> existingItem = itemRepo.findByTenantIdAndNameAndScopeTypeAndScopeId(
                tenantId, name, scopeType, scopeId);

        TprItem item;
        if (existingItem.isPresent()) {
            item = existingItem.get();
            item.setDisplayName(displayName);
            item.setDescription(description);
            item.setType(itemType);
            item = itemRepo.save(item);
            log.info("Updated existing item {} ({}) during KANON sync", item.getName(), item.getId());
        } else {
            item = new TprItem();
            item.setTenantId(tenantId);
            item.setName(name);
            item.setDisplayName(displayName);
            item.setDescription(description);
            item.setType(itemType);
            item.setScopeType(scopeType);
            item.setScopeId(scopeId);
            item.setCreatedBy(SYSTEM_USER_ID);
            item = itemRepo.save(item);
            log.info("Created new item {} ({}) from KANON sync", item.getName(), item.getId());
        }

        // 2. Find or create Version
        Optional<TprItemVersion> existingVer = versionRepo.findByItemIdAndVersionNumber(
                item.getId(), versionNumber);

        TprItemVersion version;
        if (existingVer.isPresent()) {
            version = existingVer.get();
            version.setContent(content);
            version.setContentType(ContentType.SKILL_MARKDOWN);
            if (version.getLifecycle() != Lifecycle.PUBLISHED) {
                version = versionRepo.save(version);
                version = versionService.publish(tenantId, version.getId());
            } else {
                version = versionRepo.save(version);
            }
            log.info("Updated version {} for item {}", versionNumber, item.getName());
        } else {
            version = versionService.create(
                    tenantId,
                    item.getId(),
                    versionNumber,
                    ContentType.SKILL_MARKDOWN,
                    content
            );
            version = versionService.publish(tenantId, version.getId());
            log.info("Created and published version {} for item {}", versionNumber, item.getName());
        }

        cache.invalidateTenant(tenantId);

        return new KanonSyncResponse(
                true,
                item.getId(),
                version.getId(),
                item.getName(),
                version.getVersionNumber(),
                version.getLifecycle().name(),
                "Skill successfully synchronized from KANON"
        );
    }

    private ScopeType parseScopeType(String scope) {
        if (scope == null || scope.isBlank()) return ScopeType.TENANT;
        try {
            return ScopeType.valueOf(scope.toUpperCase());
        } catch (IllegalArgumentException e) {
            return ScopeType.TENANT;
        }
    }

    private ItemType parseItemType(String type) {
        if (type == null || type.isBlank()) return ItemType.RESOURCE;
        try {
            return ItemType.valueOf(type.toUpperCase());
        } catch (IllegalArgumentException e) {
            return ItemType.RESOURCE;
        }
    }
}