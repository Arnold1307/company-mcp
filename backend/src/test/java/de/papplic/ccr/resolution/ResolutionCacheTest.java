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
        UUID tenantA = UUID.randomUUID();
        UUID tenantB = UUID.randomUUID();
        UUID user = UUID.randomUUID();
        UUID otherUser = UUID.randomUUID();
        UUID project = UUID.randomUUID();

        ResolvedItem item = new ResolvedItem(
                UUID.randomUUID(), "skill-a", "Skill A", "Desc A",
                ItemType.TOOL, ScopeType.TENANT, "content-a", "SKILL_MARKDOWN", "1.0.0", UUID.randomUUID());

        var userTenantOnly = new ResolutionCache.CacheKey(tenantA, user, null);
        var userProject = new ResolutionCache.CacheKey(tenantA, user, project);
        var otherUserSameTenant = new ResolutionCache.CacheKey(tenantA, otherUser, project);
        var sameUserIdOtherTenant = new ResolutionCache.CacheKey(tenantB, user, project);

        cache.put(userTenantOnly, List.of(item));
        cache.put(userProject, List.of(item));
        cache.put(otherUserSameTenant, List.of(item));
        cache.put(sameUserIdOtherTenant, List.of(item));

        cache.invalidateUser(tenantA, user);

        assertThat(cache.get(userTenantOnly)).isNull();
        assertThat(cache.get(userProject)).isNull();
        assertThat(cache.get(otherUserSameTenant)).containsExactly(item);
        assertThat(cache.get(sameUserIdOtherTenant)).containsExactly(item);
    }
}
