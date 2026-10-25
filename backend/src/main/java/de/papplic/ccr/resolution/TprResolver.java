package de.papplic.ccr.resolution;

import de.papplic.ccr.catalog.*;
import de.papplic.ccr.iam.ScopeType;
import de.papplic.ccr.iam.TenantContext;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.*;
import java.util.stream.Collectors;

/**
 * Resolves the effective set of TPR items visible to a user in a given project context.
 * Applies scope precedence (USER > PROJECT > TENANT) and deduplicates by name.
 * All items in scope are unconditionally included — enforcement and subscription
 * gating have been removed.
 */
@Service
@RequiredArgsConstructor
public class TprResolver {

    private final TprItemRepository itemRepo;
    private final TprItemVersionRepository versionRepo;
    private final TenantContext tenantContext;
    private final TransactionTemplate transactionTemplate;
    private final ResolutionCache cache;

    public List<ResolvedItem> resolve(UUID tenantId, UUID userId, UUID projectId) {
        var cacheKey = new ResolutionCache.CacheKey(tenantId, userId, projectId);
        List<ResolvedItem> cached = cache.get(cacheKey);
        if (cached != null) return cached;

        List<ResolvedItem> result = transactionTemplate.execute(status -> {
            tenantContext.activate(tenantId);
            return doResolve(tenantId, userId, projectId);
        });

        cache.put(cacheKey, result);
        return result;
    }

    private List<ResolvedItem> doResolve(UUID tenantId, UUID userId, UUID projectId) {
        List<TprItem> candidates = new ArrayList<>();
        candidates.addAll(itemRepo.findByTenantIdAndScopeTypeAndScopeId(tenantId, ScopeType.TENANT, tenantId));
        if (projectId != null) {
            candidates.addAll(itemRepo.findByTenantIdAndScopeTypeAndScopeId(tenantId, ScopeType.PROJECT, projectId));
        }
        candidates.addAll(itemRepo.findByTenantIdAndScopeTypeAndScopeId(tenantId, ScopeType.USER, userId));

        Map<String, List<TprItem>> byName = candidates.stream()
                .collect(Collectors.groupingBy(TprItem::getName));

        List<TprItem> winners = new ArrayList<>();
        for (var entry : byName.entrySet()) {
            TprItem winner = entry.getValue().stream()
                    .max(Comparator.comparingInt(i -> scopePrecedence(i.getScopeType())))
                    .orElse(null);
            if (winner != null) {
                winners.add(winner);
            }
        }

        if (winners.isEmpty()) {
            return List.of();
        }

        List<UUID> winnerItemIds = winners.stream().map(TprItem::getId).toList();
        List<TprItemVersion> versions = versionRepo.findByItemIdInAndChannelAndLifecycle(
                winnerItemIds, Channel.STABLE, Lifecycle.PUBLISHED);

        Map<UUID, TprItemVersion> versionByItemId = versions.stream()
                .collect(Collectors.toMap(
                        TprItemVersion::getItemId,
                        v -> v,
                        (v1, v2) -> v1.getCreatedAt().isAfter(v2.getCreatedAt()) ? v1 : v2));

        List<ResolvedItem> result = new ArrayList<>();
        for (TprItem winner : winners) {
            TprItemVersion v = versionByItemId.get(winner.getId());
            if (v == null) continue;

            result.add(new ResolvedItem(
                    winner.getId(), winner.getName(), winner.getDisplayName(),
                    winner.getDescription(), winner.getType(), winner.getScopeType(),
                    v.getContent(), v.getContentType().name(), v.getVersionNumber(), v.getId()));
        }
        return result;
    }

    private int scopePrecedence(ScopeType scope) {
        return switch (scope) {
            case TENANT -> 0;
            case PROJECT -> 1;
            case USER -> 2;
        };
    }
}
