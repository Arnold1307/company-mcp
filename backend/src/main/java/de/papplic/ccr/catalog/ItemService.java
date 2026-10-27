package de.papplic.ccr.catalog;

import de.papplic.ccr.audit.AuditEventService;
import de.papplic.ccr.iam.ScopeType;
import de.papplic.ccr.iam.TenantContext;
import de.papplic.ccr.iam.exception.ForbiddenException;
import de.papplic.ccr.resolution.ResolutionCache;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.NoSuchElementException;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class ItemService {

    private final TprItemRepository itemRepo;
    private final SubscriptionRepository subscriptionRepo;
    private final TenantContext tenantContext;
    private final ResolutionCache cache;
    private final AuditEventService auditEventService;

    @Transactional(readOnly = true)
    public List<TprItem> findAll(UUID tenantId) {
        tenantContext.activate(tenantId);
        return itemRepo.findAllByTenantId(tenantId);
    }

    @Transactional(readOnly = true)
    public List<TprItem> findByFilters(UUID tenantId, ItemType type, ScopeType scopeType, UUID scopeId) {
        tenantContext.activate(tenantId);
        return itemRepo.findByFilters(tenantId, type, scopeType, scopeId);
    }

    @Transactional(readOnly = true)
    public Page<TprItem> findPageByFilters(UUID tenantId, ItemType type, ScopeType scopeType, UUID scopeId, Pageable pageable) {
        tenantContext.activate(tenantId);
        return itemRepo.findPageByFilters(tenantId, type, scopeType, scopeId, pageable);
    }

    @Transactional(readOnly = true)
    public TprItem findById(UUID tenantId, UUID itemId) {
        tenantContext.activate(tenantId);
        return requireItemInTenant(tenantId, itemId);
    }

    private TprItem requireItemInTenant(UUID requiredTenantId, UUID itemId) {
        TprItem item = itemRepo.findById(itemId)
                .orElseThrow(() -> new NoSuchElementException("Item not found"));
        if (!item.getTenantId().equals(requiredTenantId)) {
            throw new ForbiddenException("Item " + itemId + " not in tenant " + requiredTenantId);
        }
        return item;
    }

    @Transactional
    public TprItem create(UUID tenantId, String name, String displayName, String description,
                          ItemType type, ScopeType scopeType, UUID scopeId, UUID createdBy) {
        tenantContext.activate(tenantId);
        TprItem item = new TprItem();
        item.setTenantId(tenantId);
        item.setName(name);
        item.setDisplayName(displayName);
        item.setDescription(description);
        item.setType(type);
        item.setScopeType(scopeType);
        item.setScopeId(scopeId);
        item.setCreatedBy(createdBy);
        TprItem saved = itemRepo.save(item);
        cache.invalidateTenant(tenantId);
        auditEventService.record(tenantId, createdBy, "ITEM_CREATED", "ITEM", saved.getId(),
                java.util.Map.of("name", saved.getName(), "scopeType", saved.getScopeType().name()));
        return saved;
    }

    @Transactional
    public TprItem update(UUID tenantId, UUID itemId, String displayName, String description) {
        return update(tenantId, itemId, displayName, description, null);
    }

    @Transactional
    public TprItem update(UUID tenantId, UUID itemId, String displayName, String description, UUID actorId) {
        if (displayName == null || displayName.trim().isEmpty()) {
            throw new IllegalArgumentException("displayName must not be blank");
        }
        tenantContext.activate(tenantId);
        TprItem item = requireItemInTenant(tenantId, itemId);
        item.setDisplayName(displayName.trim());
        if (description != null) item.setDescription(description);
        TprItem saved = itemRepo.save(item);
        cache.invalidateTenant(tenantId);
        if (actorId != null) {
            auditEventService.record(tenantId, actorId, "ITEM_UPDATED", "ITEM", itemId,
                    java.util.Map.of("displayName", saved.getDisplayName()));
        }
        return saved;
    }

    @Transactional
    public void delete(UUID tenantId, UUID itemId) {
        delete(tenantId, itemId, null);
    }

    @Transactional
    public void delete(UUID tenantId, UUID itemId, UUID actorId) {
        tenantContext.activate(tenantId);
        TprItem item = requireItemInTenant(tenantId, itemId);
        boolean hasActiveSubscriptions = subscriptionRepo.findByItemId(itemId).stream()
                .anyMatch(Subscription::isOptedIn);
        if (hasActiveSubscriptions) {
            throw new IllegalStateException("Cannot delete item with active subscriptions");
        }
        itemRepo.delete(item);
        cache.invalidateTenant(tenantId);
        if (actorId != null) {
            auditEventService.record(tenantId, actorId, "ITEM_DELETED", "ITEM", itemId,
                    java.util.Map.of("name", item.getName()));
        }
    }
}
