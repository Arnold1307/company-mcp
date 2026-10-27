package de.papplic.ccr.resolution;

import de.papplic.ccr.catalog.*;
import de.papplic.ccr.iam.ScopeType;
import de.papplic.ccr.iam.TenantContext;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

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
        return resolve(tenantId, userId, projectId, null);
    }

    public List<ResolvedItem> resolve(UUID tenantId, UUID userId, UUID projectId, UUID simulateVersionId) {
        if (simulateVersionId == null) {
            var cacheKey = new ResolutionCache.CacheKey(tenantId, userId, projectId);
            List<ResolvedItem> cached = cache.get(cacheKey);
            if (cached != null) return cached;

            List<ResolvedItem> result = transactionTemplate.execute(status -> {
                tenantContext.activate(tenantId);
                return doResolve(tenantId, userId, projectId, null);
            });

            cache.put(cacheKey, result);
            return result;
        }

        return transactionTemplate.execute(status -> {
            tenantContext.activate(tenantId);
            return doResolve(tenantId, userId, projectId, simulateVersionId);
        });
    }

    private List<ResolvedItem> doResolve(UUID tenantId, UUID userId, UUID projectId, UUID simulateVersionId) {
        List<TprItem> candidates = new ArrayList<>();
        candidates.addAll(itemRepo.findByTenantIdAndScopeTypeAndScopeId(tenantId, ScopeType.TENANT, tenantId));
        if (projectId != null) {
            candidates.addAll(itemRepo.findByTenantIdAndScopeTypeAndScopeId(tenantId, ScopeType.PROJECT, projectId));
        }
        candidates.addAll(itemRepo.findByTenantIdAndScopeTypeAndScopeId(tenantId, ScopeType.USER, userId));

        TprItemVersion simVersion = null;
        if (simulateVersionId != null) {
            simVersion = versionRepo.findById(simulateVersionId)
                    .orElseThrow(() -> new ResponseStatusException(
                            HttpStatus.NOT_FOUND, "Simulated version not found: " + simulateVersionId));
            if (!simVersion.getTenantId().equals(tenantId)) {
                throw new ResponseStatusException(
                        HttpStatus.FORBIDDEN, "Access denied to simulated version");
            }
            TprItem simItem = itemRepo.findById(simVersion.getItemId())
                    .orElseThrow(() -> new ResponseStatusException(
                            HttpStatus.NOT_FOUND, "Item not found for simulated version"));
            if (!simItem.getTenantId().equals(tenantId)) {
                throw new ResponseStatusException(
                        HttpStatus.FORBIDDEN, "Access denied to simulated item");
            }

            boolean inScope = switch (simItem.getScopeType()) {
                case TENANT -> simItem.getScopeId().equals(tenantId);
                case PROJECT -> projectId != null && simItem.getScopeId().equals(projectId);
                case USER -> simItem.getScopeId().equals(userId);
            };

            if (inScope && candidates.stream().noneMatch(c -> c.getId().equals(simItem.getId()))) {
                candidates.add(simItem);
            }
        }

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

        if (simVersion != null) {
            final UUID simItemId = simVersion.getItemId();
            boolean isWinner = winners.stream().anyMatch(w -> w.getId().equals(simItemId));
            if (isWinner) {
                versionByItemId.put(simItemId, simVersion);
            }
        }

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