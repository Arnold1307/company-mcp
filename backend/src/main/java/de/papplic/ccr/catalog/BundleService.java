package de.papplic.ccr.catalog;

import de.papplic.ccr.iam.ScopeType;
import de.papplic.ccr.iam.TenantContext;
import de.papplic.ccr.portal.dto.BundleImportResult;
import de.papplic.ccr.portal.dto.ItemBundle;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class BundleService {
    private static final String FORMAT_VERSION = "1.0";
    private final TprItemRepository itemRepository;
    private final TprItemVersionRepository versionRepository;
    private final ItemService itemService;
    private final VersionService versionService;
    private final TenantContext tenantContext;

    @Transactional(readOnly = true)
    public ItemBundle exportBundle(UUID tenantId, UUID itemId) {
        tenantContext.activate(tenantId);
        TprItem item = itemService.findById(tenantId, itemId);
        List<ItemBundle.VersionData> versions = versionService.findByItemId(tenantId, itemId).stream()
                .map(v -> new ItemBundle.VersionData(v.getVersionNumber(), v.getChannel(), v.getLifecycle(),
                        v.getContentType(), v.getContent()))
                .toList();
        UUID portableScopeId = item.getScopeType() == ScopeType.PROJECT ? item.getScopeId() : null;
        return new ItemBundle(FORMAT_VERSION, Instant.now(), new ItemBundle.ItemData(item.getName(),
                item.getDisplayName(), item.getDescription(), item.getType(), item.getScopeType(), portableScopeId), versions);
    }

    @Transactional
    public BundleImportResult importBundle(UUID tenantId, UUID actorId, ItemBundle bundle, boolean dryRun) {
        tenantContext.activate(tenantId);
        List<String> conflicts = validate(tenantId, actorId, bundle);
        if (!conflicts.isEmpty() || dryRun) {
            return new BundleImportResult(false, dryRun, null, conflicts);
        }

        ItemBundle.ItemData data = bundle.item();
        List<ItemBundle.VersionData> bundleVersions = bundle.versions() == null ? List.of() : bundle.versions();
        UUID scopeId = data.scopeId();
        if (data.scopeType() == ScopeType.TENANT) scopeId = tenantId;
        if (data.scopeType() == ScopeType.USER) scopeId = actorId;
        TprItem item = itemService.create(tenantId, data.name(), data.displayName(), data.description(),
                data.type(), data.scopeType(), scopeId, actorId);
        List<TprItemVersion> created = new ArrayList<>();
        for (ItemBundle.VersionData v : bundleVersions) {
            TprItemVersion version = versionService.create(tenantId, item.getId(), v.versionNumber(),
                    v.contentType(), v.content(), actorId);
            version.setChannel(v.channel() == null ? Channel.STABLE : v.channel());
            created.add(versionRepository.save(version));
        }
        for (int i = 0; i < created.size(); i++) {
            Lifecycle desired = bundleVersions.get(i).lifecycle() == null
                    ? Lifecycle.DRAFT : bundleVersions.get(i).lifecycle();
            TprItemVersion version = created.get(i);
            if (desired == Lifecycle.DEPRECATED) {
                versionService.publish(tenantId, version.getId(), actorId);
                versionService.deprecate(tenantId, version.getId(), actorId);
            } else if (desired == Lifecycle.ARCHIVED) {
                versionService.publish(tenantId, version.getId(), actorId);
                versionService.deprecate(tenantId, version.getId(), actorId);
                versionService.archive(tenantId, version.getId(), actorId);
            }
        }
        for (int i = 0; i < created.size(); i++) {
            Lifecycle desired = bundleVersions.get(i).lifecycle() == null
                    ? Lifecycle.DRAFT : bundleVersions.get(i).lifecycle();
            if (desired == Lifecycle.PUBLISHED) versionService.publish(tenantId, created.get(i).getId(), actorId);
        }
        return new BundleImportResult(true, false, item.getId(), List.of());
    }

    private List<String> validate(UUID tenantId, UUID actorId, ItemBundle bundle) {
        List<String> conflicts = new ArrayList<>();
        if (bundle == null || (bundle.formatVersion() != null && !FORMAT_VERSION.equals(bundle.formatVersion()))
                || bundle.item() == null) {
            return List.of("INVALID_BUNDLE: unsupported formatVersion or missing item metadata");
        }
        var item = bundle.item();
        if (item.name() == null || item.name().isBlank() || item.displayName() == null || item.type() == null
                || item.scopeType() == null || (item.scopeType() == ScopeType.PROJECT && item.scopeId() == null)) {
            conflicts.add("INVALID_ITEM: required item fields are missing");
            return conflicts;
        }
        UUID scopeId = item.scopeId();
        if (item.scopeType() == ScopeType.TENANT) scopeId = tenantId;
        if (item.scopeType() == ScopeType.USER) scopeId = actorId;
        if (itemRepository.existsByTenantIdAndNameAndScopeTypeAndScopeId(tenantId, item.name(), item.scopeType(), scopeId)) {
            conflicts.add("ITEM_EXISTS: " + item.name());
        }
        Set<String> numbers = new HashSet<>();
        Set<Channel> publishedChannels = new HashSet<>();
        List<ItemBundle.VersionData> versions = bundle.versions() == null ? List.of() : bundle.versions();
        for (ItemBundle.VersionData version : versions) {
            if (version.versionNumber() == null || version.versionNumber().isBlank() || version.contentType() == null
                    || version.content() == null) {
                conflicts.add("INVALID_VERSION: required version fields are missing");
                continue;
            }
            if (!numbers.add(version.versionNumber())) conflicts.add("DUPLICATE_VERSION: " + version.versionNumber());
            if (version.lifecycle() == Lifecycle.PUBLISHED) {
                Channel channel = version.channel() == null ? Channel.STABLE : version.channel();
                if (!publishedChannels.add(channel)) conflicts.add("MULTIPLE_PUBLISHED: " + channel);
            }
        }
        return conflicts;
    }
}
