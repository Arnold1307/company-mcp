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
 * Resolves the effective set of TPR items visible to a user in a given project context,
 * applying scope precedence, enforcement rules, and subscription opt-in/opt-out.
 * Protocol-free: has no knowledge of MCP or any transport concern.
 */
@Service
@RequiredArgsConstructor
public class TprResolver {

    private final TprItemRepository itemRepo;
    private final TprItemVersionRepository versionRepo;
    private final SubscriptionRepository subscriptionRepo;
    private final TenantContext tenantContext;
    private final TransactionTemplate transactionTemplate;
    private final ResolutionCache cache;

    public List<ResolvedItem> resolve(UUID tenantId, UUID userId, UUID projectId) {
        var cacheKey = new ResolutionCache.CacheKey(userId, projectId);
        List<ResolvedItem> cached = cache.get(cacheKey);
        if (cached != null) {
            return cached;
        }

        List<ResolvedItem> result = transactionTemplate.execute(status -> {
            tenantContext.activate(tenantId);
            return doResolve(tenantId, userId, projectId);
        });

        cache.put(cacheKey, result);
        return result;
    }

    private List<ResolvedItem> doResolve(UUID tenantId, UUID userId, UUID projectId) {
        // 1. Collect candidates from all scopes
        List<TprItem> candidates = new ArrayList<>();
        candidates.addAll(itemRepo.findByTenantIdAndScopeTypeAndScopeId(tenantId, ScopeType.TENANT, tenantId));
        if (projectId != null) {
            candidates.addAll(itemRepo.findByTenantIdAndScopeTypeAndScopeId(tenantId, ScopeType.PROJECT, projectId));
        }
        candidates.addAll(itemRepo.findByTenantIdAndScopeTypeAndScopeId(tenantId, ScopeType.USER, userId));

        // 2. Group by item name
        Map<String, List<TprItem>> byName = candidates.stream()
                .collect(Collectors.groupingBy(TprItem::getName));

        // Load all subscriptions for this user, keyed by item id
        List<Subscription> allSubscriptions = subscriptionRepo.findByUserId(userId);
        Map<UUID, Subscription> subsByItemId = allSubscriptions.stream()
                .collect(Collectors.toMap(Subscription::getItemId, s -> s));

        // Also build a map of subscription by item name (for cross-scope opt-in carry-over):
        // a user who opted in to "experimental-linter" at TENANT scope should still see it
        // when a different-scoped item of the same name wins by precedence.
        Map<String, Subscription> subsByItemName = new HashMap<>();
        for (Subscription sub : allSubscriptions) {
            TprItem subItem = candidates.stream()
                    .filter(c -> c.getId().equals(sub.getItemId()))
                    .findFirst()
                    .orElse(null);
            if (subItem != null) {
                // Keep the most permissive subscription per name (opted_in=true wins)
                subsByItemName.merge(subItem.getName(), sub,
                        (existing, incoming) -> incoming.isOptedIn() ? incoming : existing);
            }
        }

        List<ResolvedItem> result = new ArrayList<>();

        // 3. Apply precedence + enforcement per name
        for (var entry : byName.entrySet()) {
            String name = entry.getKey();
            List<TprItem> group = entry.getValue();

            TprItem winner = selectWinner(group);
            if (winner == null) continue;

            // 4. Apply subscriptions
            if (!shouldInclude(winner, name, subsByItemId, subsByItemName)) continue;

            // 5. Select version: latest PUBLISHED in STABLE channel
            var version = versionRepo.findFirstByItemIdAndChannelAndLifecycleOrderByCreatedAtDesc(
                    winner.getId(), Channel.STABLE, Lifecycle.PUBLISHED);
            if (version.isEmpty()) continue;

            TprItemVersion v = version.get();
            result.add(new ResolvedItem(
                    winner.getId(), winner.getName(), winner.getDisplayName(),
                    winner.getType(), winner.getScopeType(), winner.getEnforcement(),
                    v.getContent(), v.getContentType().name(), v.getVersionNumber(), v.getId()));
        }

        return result;
    }

    private TprItem selectWinner(List<TprItem> group) {
        // If any candidate has enforcement=PFLICHT → that one wins.
        // If multiple PFLICHT candidates exist, TENANT wins.
        List<TprItem> pflicht = group.stream()
                .filter(i -> i.getEnforcement() == Enforcement.PFLICHT)
                .toList();
        if (!pflicht.isEmpty()) {
            return pflicht.stream()
                    .min(Comparator.comparingInt(i -> scopePrecedence(i.getScopeType())))
                    .orElse(pflicht.get(0));
        }
        // Otherwise: USER > PROJECT > TENANT (highest precedence number wins)
        return group.stream()
                .max(Comparator.comparingInt(i -> scopePrecedence(i.getScopeType())))
                .orElse(null);
    }

    private int scopePrecedence(ScopeType scope) {
        return switch (scope) {
            case TENANT -> 0;
            case PROJECT -> 1;
            case USER -> 2;
        };
    }

    private boolean shouldInclude(TprItem item, String name,
                                   Map<UUID, Subscription> subsByItemId,
                                   Map<String, Subscription> subsByItemName) {
        return switch (item.getEnforcement()) {
            case PFLICHT -> true;
            case STANDARD -> {
                // Included unless the user opted out (opted_in=false) for this specific item.
                Subscription sub = subsByItemId.get(item.getId());
                yield sub == null || sub.isOptedIn();
            }
            case OPTIONAL -> {
                // Excluded unless the user opted in (opted_in=true), checked first by the exact
                // item id, then by name across scopes (see subsByItemName above).
                Subscription sub = subsByItemId.get(item.getId());
                if (sub != null && sub.isOptedIn()) yield true;
                Subscription nameSub = subsByItemName.get(name);
                yield nameSub != null && nameSub.isOptedIn();
            }
        };
    }
}
