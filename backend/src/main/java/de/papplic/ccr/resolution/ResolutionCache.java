package de.papplic.ccr.resolution;

import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

@Component
public class ResolutionCache {

    private static final long TTL_SECONDS = 300; // 5 minutes
    private static final int MAX_ENTRIES = 1000;

    public record CacheKey(UUID tenantId, UUID userId, UUID projectId) {}

    private record CacheEntry(List<ResolvedItem> items, Instant expiresAt) {}

    private final ConcurrentHashMap<CacheKey, CacheEntry> cache = new ConcurrentHashMap<>();

    public List<ResolvedItem> get(CacheKey key) {
        CacheEntry entry = cache.get(key);
        if (entry == null || entry.expiresAt().isBefore(Instant.now())) {
            cache.remove(key);
            return null;
        }
        return entry.items();
    }

    public void put(CacheKey key, List<ResolvedItem> items) {
        if (cache.size() >= MAX_ENTRIES) {
            evictExpired();
        }
        cache.put(key, new CacheEntry(List.copyOf(items), Instant.now().plusSeconds(TTL_SECONDS)));
    }

    public void invalidate(UUID tenantId, UUID userId, UUID projectId) {
        cache.remove(new CacheKey(tenantId, userId, projectId));
    }

    /**
     * Evicts all cached entries belonging to the given user in the given tenant.
     */
    public void invalidateUser(UUID tenantId, UUID userId) {
        if (tenantId == null || userId == null) {
            return;
        }
        cache.keySet().removeIf(key -> tenantId.equals(key.tenantId()) && userId.equals(key.userId()));
    }

    /**
     * Evicts all cached entries belonging to the given tenant.
     * Avoids invalidating unrelated tenants when an item or version changes.
     */
    public void invalidateTenant(UUID tenantId) {
        if (tenantId == null) {
            invalidateAll();
            return;
        }
        cache.keySet().removeIf(key -> tenantId.equals(key.tenantId()));
    }

    /**
     * Evicts every cached entry (all projects) of one user within one tenant,
     * e.g. after that user's role bindings changed.
     */
    public void invalidateUser(UUID tenantId, UUID userId) {
        cache.keySet().removeIf(key -> Objects.equals(tenantId, key.tenantId()) && Objects.equals(userId, key.userId()));
    }

    public void invalidateAll() {
        cache.clear();
    }

    private void evictExpired() {
        Instant now = Instant.now();
        cache.entrySet().removeIf(e -> e.getValue().expiresAt().isBefore(now));
    }
}
