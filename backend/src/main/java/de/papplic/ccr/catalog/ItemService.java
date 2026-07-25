package de.papplic.ccr.catalog;

import de.papplic.ccr.iam.ScopeType;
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
public class ItemService {

    private final TprItemRepository itemRepo;
    private final SubscriptionRepository subscriptionRepo;
    private final TenantContext tenantContext;
    private final ResolutionCache cache;

    @Transactional(readOnly = true)
    public List<TprItem> findAll(UUID tenantId) {
        tenantContext.activate(tenantId);
        return itemRepo.findAllByTenantId(tenantId);
    }

    @Transactional(readOnly = true)
    public List<TprItem> findByType(UUID tenantId, ItemType type) {
        tenantContext.activate(tenantId);
        return itemRepo.findAllByTenantId(tenantId).stream()
                .filter(i -> i.getType() == type)
                .toList();
    }

    @Transactional(readOnly = true)
    public TprItem findById(UUID tenantId, UUID itemId) {
        tenantContext.activate(tenantId);
        return requireItemInTenant(tenantId, itemId);
    }

    /**
     * Loads an item and asserts it belongs to {@code requiredTenantId}. This is the
     * application-layer IDOR guard: even if Row-Level Security is bypassed and the
     * repository returns a foreign-tenant row, a cross-tenant access fails here.
     */
    private TprItem requireItemInTenant(UUID requiredTenantId, UUID itemId) {
        TprItem item = itemRepo.findById(itemId)
                .orElseThrow(() -> new NoSuchElementException("Item not found"));
        if (!item.getTenantId().equals(requiredTenantId)) {
            throw new ForbiddenException(
                    "Item " + itemId + " not in tenant " + requiredTenantId);
        }
        return item;
    }

    @Transactional
    public TprItem create(UUID tenantId, String name, String displayName, String description,
                          ItemType type, ScopeType scopeType, UUID scopeId,
                          Enforcement enforcement, UUID createdBy) {
        tenantContext.activate(tenantId);
        TprItem item = new TprItem();
        item.setTenantId(tenantId);
        item.setName(name);
        item.setDisplayName(displayName);
        item.setDescription(description);
        item.setType(type);
        item.setScopeType(scopeType);
        item.setScopeId(scopeId);
        item.setEnforcement(enforcement);
        item.setCreatedBy(createdBy);
        TprItem saved = itemRepo.save(item);
        cache.invalidateAll();
        return saved;
    }

    @Transactional
    public TprItem update(UUID tenantId, UUID itemId, String displayName, String description,
                          Enforcement enforcement) {
        tenantContext.activate(tenantId);
        TprItem item = requireItemInTenant(tenantId, itemId);
        item.setDisplayName(displayName);
        if (description != null) item.setDescription(description);
        item.setEnforcement(enforcement);
        TprItem saved = itemRepo.save(item);
        cache.invalidateAll();
        return saved;
    }

    @Transactional
    public void delete(UUID tenantId, UUID itemId) {
        tenantContext.activate(tenantId);
        TprItem item = requireItemInTenant(tenantId, itemId);
        if (item.getEnforcement() == Enforcement.PFLICHT) {
            throw new IllegalStateException("Cannot delete PFLICHT items");
        }
        boolean hasActiveSubscriptions = subscriptionRepo.findByItemId(itemId).stream()
                .anyMatch(Subscription::isOptedIn);
        if (hasActiveSubscriptions) {
            throw new IllegalStateException("Cannot delete item with active subscriptions");
        }
        itemRepo.delete(item);
        cache.invalidateAll();
    }
}
