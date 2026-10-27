package de.papplic.ccr.resolution;

import de.papplic.ccr.catalog.ItemType;
import de.papplic.ccr.iam.ScopeType;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class ResolutionCacheTest {

    @Test
    void invalidateTenant_evictsOnlyMatchingTenant() {
        ResolutionCache cache = new ResolutionCache();
        UUID tenantA = UUID.randomUUID();
        UUID tenantB = UUID.randomUUID();
        UUID userA = UUID.randomUUID();
        UUID userB = UUID.randomUUID();

        ResolvedItem itemA = new ResolvedItem(
                UUID.randomUUID(), "skill-a", "Skill A", "Desc A",
                ItemType.TOOL, ScopeType.TENANT, "content-a", "SKILL_MARKDOWN", "1.0.0", UUID.randomUUID());
        ResolvedItem itemB = new ResolvedItem(
                UUID.randomUUID(), "skill-b", "Skill B", "Desc B",
                ItemType.TOOL, ScopeType.TENANT, "content-b", "SKILL_MARKDOWN", "1.0.0", UUID.randomUUID());

        var keyA = new ResolutionCache.CacheKey(tenantA, userA, null);
        var keyB = new ResolutionCache.CacheKey(tenantB, userB, null);

        cache.put(keyA, List.of(itemA));
        cache.put(keyB, List.of(itemB));

        cache.invalidateTenant(tenantA);

        assertThat(cache.get(keyA)).isNull();
        assertThat(cache.get(keyB)).containsExactly(itemB);
    }

    @Test
    void invalidateUser_dropsOnlyThatUsersEntries() {
        ResolutionCache cache = new ResolutionCache();
        UUID tenant = UUID.randomUUID();
        UUID userA = UUID.randomUUID();
        UUID userB = UUID.randomUUID();

        ResolvedItem item = new ResolvedItem(
                UUID.randomUUID(), "skill-a", "Skill A", "Desc A",
                ItemType.TOOL, ScopeType.TENANT, "content-a", "SKILL_MARKDOWN", "1.0.0", UUID.randomUUID());

        var keyA1 = new ResolutionCache.CacheKey(tenant, userA, null);
        var keyA2 = new ResolutionCache.CacheKey(tenant, userA, UUID.randomUUID());
        var keyB = new ResolutionCache.CacheKey(tenant, userB, null);

        cache.put(keyA1, List.of(item));
        cache.put(keyA2, List.of(item));
        cache.put(keyB, List.of(item));

        cache.invalidateUser(tenant, userA);

        assertThat(cache.get(keyA1)).isNull();
        assertThat(cache.get(keyA2)).isNull();
        assertThat(cache.get(keyB)).containsExactly(item);
    }
}
