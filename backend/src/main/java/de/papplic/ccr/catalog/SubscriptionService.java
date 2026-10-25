package de.papplic.ccr.catalog;

import de.papplic.ccr.iam.TenantContext;
import de.papplic.ccr.iam.exception.ForbiddenException;
import de.papplic.ccr.resolution.ResolutionCache;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class SubscriptionService {

    private final SubscriptionRepository subscriptionRepo;
    private final TprItemRepository itemRepo;
    private final TenantContext tenantContext;
    private final ResolutionCache cache;

    @Transactional(readOnly = true)
    public List<Subscription> findByUser(UUID tenantId, UUID userId) {
        tenantContext.activate(tenantId);
        return subscriptionRepo.findByUserId(userId);
    }

    @Transactional(readOnly = true)
    public Optional<Subscription> findByUserAndItem(UUID tenantId, UUID userId, UUID itemId) {
        tenantContext.activate(tenantId);
        return subscriptionRepo.findByUserIdAndItemId(userId, itemId);
    }

    @Transactional
    public Subscription setSubscription(UUID tenantId, UUID userId, UUID itemId, boolean optedIn) {
        tenantContext.activate(tenantId);
        requireItemInTenant(tenantId, itemId);
        Subscription sub = subscriptionRepo.findByUserIdAndItemId(userId, itemId)
                .orElseGet(() -> {
                    Subscription s = new Subscription();
                    s.setTenantId(tenantId);
                    s.setUserId(userId);
                    s.setItemId(itemId);
                    return s;
                });
        sub.setOptedIn(optedIn);
        Subscription saved = subscriptionRepo.save(sub);
        cache.invalidateTenant(tenantId);
        return saved;
    }

    /**
     * Asserts the target item belongs to {@code requiredTenantId} before a
     * subscription is created or modified. Prevents a user in one tenant from
     * subscribing to an item owned by another tenant (application-layer IDOR guard).
     */
    private void requireItemInTenant(UUID requiredTenantId, UUID itemId) {
        TprItem item = itemRepo.findById(itemId)
                .orElseThrow(() -> new NoSuchElementException("Item not found"));
        if (!item.getTenantId().equals(requiredTenantId)) {
            throw new ForbiddenException(
                    "Item " + itemId + " not in tenant " + requiredTenantId);
        }
    }

    @Transactional
    public void removeSubscription(UUID tenantId, UUID userId, UUID itemId) {
        tenantContext.activate(tenantId);
        subscriptionRepo.findByUserIdAndItemId(userId, itemId)
                .ifPresent(sub -> {
                    subscriptionRepo.delete(sub);
                    cache.invalidateTenant(tenantId);
                });
    }
}
