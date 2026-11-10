package de.papplic.ccr.catalog;

import de.papplic.ccr.audit.AuditEventService;
import de.papplic.ccr.iam.TenantContext;
import de.papplic.ccr.iam.exception.ForbiddenException;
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
    private final AuditEventService auditEventService;

    @Transactional(readOnly = true)
    public List<TprItemVersion> findByItemId(UUID tenantId, UUID itemId) {
        tenantContext.activate(tenantId);
        return versionRepo.findByItemId(itemId);
    }

    @Transactional(readOnly = true)
    public TprItemVersion findById(UUID tenantId, UUID versionId) {
        tenantContext.activate(tenantId);
        return requireVersionInTenant(tenantId, versionId);
    }

    /**
     * Loads a version and asserts it belongs to {@code requiredTenantId}. The
     * version carries its own {@code tenant_id}, so ownership is validated directly.
     * This is the application-layer IDOR guard complementing Row-Level Security.
     */
    private TprItemVersion requireVersionInTenant(UUID requiredTenantId, UUID versionId) {
        TprItemVersion version = versionRepo.findById(versionId)
                .orElseThrow(() -> new NoSuchElementException("Version not found"));
        return requireTenantOwnership(requiredTenantId, versionId, version);
    }

    private TprItemVersion requireVersionInTenantForUpdate(UUID requiredTenantId, UUID versionId) {
        TprItemVersion version = versionRepo.findByIdForUpdate(versionId)
                .orElseThrow(() -> new NoSuchElementException("Version not found"));
        return requireTenantOwnership(requiredTenantId, versionId, version);
    }

    private TprItemVersion requireTenantOwnership(UUID requiredTenantId, UUID versionId, TprItemVersion version) {
        if (!version.getTenantId().equals(requiredTenantId)) {
            throw new ForbiddenException(
                    "Version " + versionId + " not in tenant " + requiredTenantId);
        }
        return version;
    }

    @Transactional
    public TprItemVersion create(UUID tenantId, UUID itemId, String versionNumber,
                                  ContentType contentType, String content) {
        return create(tenantId, itemId, versionNumber, contentType, content, null);
    }

    @Transactional
    public TprItemVersion create(UUID tenantId, UUID itemId, String versionNumber,
                                  ContentType contentType, String content, UUID actorId) {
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
        cache.invalidateTenant(tenantId);
        if (actorId != null) {
            auditEventService.record(tenantId, actorId, "VERSION_CREATED", "VERSION", saved.getId(),
                    versionDetails(saved));
        }
        return saved;
    }

    @Transactional
    public TprItemVersion updateDraft(UUID tenantId, UUID versionId,
                                      ContentType contentType, String content) {
        return updateDraft(tenantId, versionId, contentType, content, null);
    }

    @Transactional
    public TprItemVersion updateDraft(UUID tenantId, UUID versionId,
                                      ContentType contentType, String content, UUID actorId) {
        tenantContext.activate(tenantId);
        TprItemVersion version = requireVersionInTenantForUpdate(tenantId, versionId);
        if (version.getLifecycle() != Lifecycle.DRAFT) {
            throw new IllegalStateException("Only DRAFT versions can be edited");
        }
        version.setContentType(contentType);
        version.setContent(content);
        TprItemVersion saved = versionRepo.save(version);
        cache.invalidateTenant(tenantId);
        if (actorId != null) {
            auditEventService.record(tenantId, actorId, "VERSION_EDITED", "VERSION", versionId,
                    versionDetails(saved));
        }
        return saved;
    }

    @Transactional
    public void deleteDraft(UUID tenantId, UUID versionId) {
        deleteDraft(tenantId, versionId, null);
    }

    @Transactional
    public void deleteDraft(UUID tenantId, UUID versionId, UUID actorId) {
        tenantContext.activate(tenantId);
        TprItemVersion version = requireVersionInTenantForUpdate(tenantId, versionId);
        if (version.getLifecycle() != Lifecycle.DRAFT) {
            throw new IllegalStateException("Only DRAFT versions can be deleted");
        }
        versionRepo.delete(version);
        cache.invalidateTenant(tenantId);
        if (actorId != null) {
            auditEventService.record(tenantId, actorId, "VERSION_DISCARDED", "VERSION", versionId,
                    versionDetails(version));
        }
    }

    @Transactional
    public TprItemVersion publish(UUID tenantId, UUID versionId) {
        return publish(tenantId, versionId, null);
    }

    @Transactional
    public TprItemVersion publish(UUID tenantId, UUID versionId, UUID actorId) {
        tenantContext.activate(tenantId);
        TprItemVersion version = requireVersionInTenantForUpdate(tenantId, versionId);
        if (version.getLifecycle() != Lifecycle.DRAFT) {
            throw new IllegalStateException("Only DRAFT versions can be published");
        }
        return makePublished(tenantId, version, actorId, "VERSION_PUBLISHED");
    }

    @Transactional
    public TprItemVersion republish(UUID tenantId, UUID versionId) {
        return republish(tenantId, versionId, null);
    }

    @Transactional
    public TprItemVersion republish(UUID tenantId, UUID versionId, UUID actorId) {
        tenantContext.activate(tenantId);
        TprItemVersion version = requireVersionInTenantForUpdate(tenantId, versionId);
        if (version.getLifecycle() != Lifecycle.DEPRECATED) {
            throw new IllegalStateException("Only DEPRECATED versions can be republished");
        }
        return makePublished(tenantId, version, actorId, "VERSION_ROLLED_BACK");
    }

    private TprItemVersion makePublished(UUID tenantId, TprItemVersion version, UUID actorId, String action) {
        // Auto-deprecate the previous PUBLISHED version in the same channel. Flush it before the
        // new version becomes PUBLISHED: the V10 partial unique index rejects two PUBLISHED rows,
        // and Hibernate does not guarantee the order of the two UPDATEs otherwise.
        versionRepo.findFirstByItemIdAndChannelAndLifecycleOrderByCreatedAtDesc(
                version.getItemId(), version.getChannel(), Lifecycle.PUBLISHED)
                .ifPresent(prev -> {
                    prev.setLifecycle(Lifecycle.DEPRECATED);
                    versionRepo.saveAndFlush(prev);
                });
        version.setLifecycle(Lifecycle.PUBLISHED);
        TprItemVersion saved = versionRepo.save(version);
        cache.invalidateTenant(tenantId);
        if (actorId != null) {
            auditEventService.record(tenantId, actorId, action, "VERSION", saved.getId(), versionDetails(saved));
        }
        return saved;
    }

    @Transactional
    public TprItemVersion deprecate(UUID tenantId, UUID versionId) {
        return deprecate(tenantId, versionId, null);
    }

    @Transactional
    public TprItemVersion deprecate(UUID tenantId, UUID versionId, UUID actorId) {
        tenantContext.activate(tenantId);
        TprItemVersion version = requireVersionInTenant(tenantId, versionId);
        if (version.getLifecycle() != Lifecycle.PUBLISHED) {
            throw new IllegalStateException("Only PUBLISHED versions can be deprecated");
        }
        version.setLifecycle(Lifecycle.DEPRECATED);
        TprItemVersion saved = versionRepo.save(version);
        cache.invalidateTenant(tenantId);
        if (actorId != null) {
            auditEventService.record(tenantId, actorId, "VERSION_DEPRECATED", "VERSION", versionId,
                    versionDetails(saved));
        }
        return saved;
    }

    @Transactional
    public TprItemVersion archive(UUID tenantId, UUID versionId) {
        return archive(tenantId, versionId, null);
    }

    @Transactional
    public TprItemVersion archive(UUID tenantId, UUID versionId, UUID actorId) {
        tenantContext.activate(tenantId);
        TprItemVersion version = requireVersionInTenant(tenantId, versionId);
        if (version.getLifecycle() != Lifecycle.DEPRECATED) {
            throw new IllegalStateException("Only DEPRECATED versions can be archived");
        }
        version.setLifecycle(Lifecycle.ARCHIVED);
        TprItemVersion saved = versionRepo.save(version);
        cache.invalidateTenant(tenantId);
        if (actorId != null) {
            auditEventService.record(tenantId, actorId, "VERSION_ARCHIVED", "VERSION", versionId,
                    versionDetails(saved));
        }
        return saved;
    }

    private java.util.Map<String, Object> versionDetails(TprItemVersion version) {
        return java.util.Map.of("itemId", version.getItemId().toString(),
                "versionNumber", version.getVersionNumber(), "contentType", version.getContentType().name());
    }
}
