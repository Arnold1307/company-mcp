package de.papplic.ccr.resolution;

import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

@Component
public class ResolutionCache {

    private static final long TTL_SECONDS = 300; // 5 minutes

    public record CacheKey(UUID userId, UUID projectId) {}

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
        cache.put(key, new CacheEntry(List.copyOf(items), Instant.now().plusSeconds(TTL_SECONDS)));
    }

    public void invalidate(UUID userId, UUID projectId) {
        cache.remove(new CacheKey(userId, projectId));
    }

    public void invalidateAll() {
        cache.clear();
    }
}
