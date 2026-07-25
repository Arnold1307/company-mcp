package de.papplic.ccr.catalog;

import de.papplic.ccr.iam.TenantContext;
import de.papplic.ccr.iam.exception.ForbiddenException;
import de.papplic.ccr.resolution.ResolutionCache;
import org.junit.jupiter.api.Test;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Unit tests for the tenant-ownership (IDOR) checks in {@link SubscriptionService}.
 * A subscription targets an item; the service verifies the item belongs to the
 * caller's tenant before opting in/out, preventing a user in tenant A from
 * subscribing to an item owned by tenant B.
 */
class SubscriptionServiceTest {

    private final SubscriptionRepository subscriptionRepo = mock(SubscriptionRepository.class);
    private final TprItemRepository itemRepo = mock(TprItemRepository.class);
    private final TenantContext tenantContext = mock(TenantContext.class);
    private final ResolutionCache cache = mock(ResolutionCache.class);

    private final SubscriptionService service =
            new SubscriptionService(subscriptionRepo, itemRepo, tenantContext, cache);

    @Test
    void setSubscriptionSucceedsWhenItemInTenant() {
        UUID tenantId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        UUID itemId = UUID.randomUUID();

        TprItem item = new TprItem();
        item.setTenantId(tenantId);
        when(itemRepo.findById(itemId)).thenReturn(Optional.of(item));
        when(subscriptionRepo.findByUserIdAndItemId(userId, itemId)).thenReturn(Optional.empty());
        when(subscriptionRepo.save(any(Subscription.class))).thenAnswer(inv -> inv.getArgument(0));

        Subscription result = service.setSubscription(tenantId, userId, itemId, true);

        assertThat(result.getTenantId()).isEqualTo(tenantId);
        assertThat(result.getItemId()).isEqualTo(itemId);
        assertThat(result.isOptedIn()).isTrue();
    }

    @Test
    void setSubscriptionThrowsForbiddenWhenItemInForeignTenant() {
        UUID callerTenant = UUID.randomUUID();
        UUID foreignTenant = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        UUID itemId = UUID.randomUUID();

        TprItem item = new TprItem();
        item.setTenantId(foreignTenant);
        when(itemRepo.findById(itemId)).thenReturn(Optional.of(item));

        assertThatThrownBy(() -> service.setSubscription(callerTenant, userId, itemId, true))
                .isInstanceOf(ForbiddenException.class)
                .hasMessageContaining(itemId.toString());
    }
}
