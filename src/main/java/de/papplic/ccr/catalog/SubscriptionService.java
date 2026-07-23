package de.papplic.ccr.catalog;

import de.papplic.ccr.iam.TenantContext;
import de.papplic.ccr.resolution.ResolutionCache;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class SubscriptionService {

    private final SubscriptionRepository subscriptionRepo;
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
        cache.invalidateAll();
        return saved;
    }

    @Transactional
    public void removeSubscription(UUID tenantId, UUID userId, UUID itemId) {
        tenantContext.activate(tenantId);
        subscriptionRepo.findByUserIdAndItemId(userId, itemId)
                .ifPresent(sub -> {
                    subscriptionRepo.delete(sub);
                    cache.invalidateAll();
                });
    }
}
