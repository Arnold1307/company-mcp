package de.papplic.ccr.catalog;

import de.papplic.ccr.iam.TenantContext;
import de.papplic.ccr.resolution.ResolutionCache;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.NoSuchElementException;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class VersionService {

    private final TprItemVersionRepository versionRepo;
    private final TenantContext tenantContext;
    private final ResolutionCache cache;

    @Transactional(readOnly = true)
    public List<TprItemVersion> findByItemId(UUID tenantId, UUID itemId) {
        tenantContext.activate(tenantId);
        return versionRepo.findByItemId(itemId);
    }

    @Transactional(readOnly = true)
    public TprItemVersion findById(UUID tenantId, UUID versionId) {
        tenantContext.activate(tenantId);
        return versionRepo.findById(versionId).orElseThrow(() -> new NoSuchElementException("Version not found"));
    }

    @Transactional
    public TprItemVersion create(UUID tenantId, UUID itemId, String versionNumber,
                                  ContentType contentType, String content) {
        tenantContext.activate(tenantId);
        TprItemVersion version = new TprItemVersion();
        version.setTenantId(tenantId);
        version.setItemId(itemId);
        version.setVersionNumber(versionNumber);
        version.setChannel(Channel.STABLE);
        version.setLifecycle(Lifecycle.DRAFT);
        version.setContentType(contentType);
        version.setContent(content);
        TprItemVersion saved = versionRepo.save(version);
        cache.invalidateAll();
        return saved;
    }

    @Transactional
    public TprItemVersion publish(UUID tenantId, UUID versionId) {
        tenantContext.activate(tenantId);
        TprItemVersion version = versionRepo.findById(versionId)
                .orElseThrow(() -> new NoSuchElementException("Version not found"));
        if (version.getLifecycle() != Lifecycle.DRAFT) {
            throw new IllegalStateException("Only DRAFT versions can be published");
        }
        // Auto-deprecate the previous PUBLISHED version in the same channel
        versionRepo.findFirstByItemIdAndChannelAndLifecycleOrderByCreatedAtDesc(
                version.getItemId(), version.getChannel(), Lifecycle.PUBLISHED)
                .ifPresent(prev -> {
                    prev.setLifecycle(Lifecycle.DEPRECATED);
                    versionRepo.save(prev);
                });
        version.setLifecycle(Lifecycle.PUBLISHED);
        TprItemVersion saved = versionRepo.save(version);
        cache.invalidateAll();
        return saved;
    }

    @Transactional
    public TprItemVersion deprecate(UUID tenantId, UUID versionId) {
        tenantContext.activate(tenantId);
        TprItemVersion version = versionRepo.findById(versionId)
                .orElseThrow(() -> new NoSuchElementException("Version not found"));
        if (version.getLifecycle() != Lifecycle.PUBLISHED) {
            throw new IllegalStateException("Only PUBLISHED versions can be deprecated");
        }
        version.setLifecycle(Lifecycle.DEPRECATED);
        TprItemVersion saved = versionRepo.save(version);
        cache.invalidateAll();
        return saved;
    }

    @Transactional
    public TprItemVersion archive(UUID tenantId, UUID versionId) {
        tenantContext.activate(tenantId);
        TprItemVersion version = versionRepo.findById(versionId)
                .orElseThrow(() -> new NoSuchElementException("Version not found"));
        if (version.getLifecycle() != Lifecycle.DEPRECATED) {
            throw new IllegalStateException("Only DEPRECATED versions can be archived");
        }
        version.setLifecycle(Lifecycle.ARCHIVED);
        TprItemVersion saved = versionRepo.save(version);
        cache.invalidateAll();
        return saved;
    }
}
