---
name: profile-queries
description: Profile database queries in TPR-Plattform to identify N+1 problems and slow query paths
---

# Skill: Profile Database Queries

Analyzes resolver and catalog queries to find performance bottlenecks.

## Usage

```
/profile-queries
```

## What This Does

1. **Analyzes query patterns in resolver**
   - Checks for N+1 query antipatterns
   - Identifies multiple queries per item resolution
   - Suggests JOIN fetch strategies

2. **Profiles catalog mutations**
   - Checks item/version/subscription save patterns
   - Identifies unnecessary queries on update
   - Suggests eager loading improvements

3. **Examines subscription lookups**
   - Profiles subscription resolution per user
   - Identifies cross-query dependencies
   - Suggests caching opportunities

4. **Checks MCP tool queries**
   - Analyzes skill_search query cost
   - Profiles load_skill resolver call
   - Identifies resolver cache reuse

## Expected Output

```
## Query Profile Report

### Resolver.resolve(tenantId, userId, projectId)
- Base query: tpr_item (1 query)
- Per-item: tpr_item_version (N queries per item)
  ❌ N+1 pattern detected: use JOIN FETCH or batch load
  
### Recommendation: Add LEFT JOIN FETCH tpr_item_version in resolver query
  - Impact: Reduce from (1 + N) queries to 1 query
  - Estimated latency gain: 50-200ms per resolve call

### SubscriptionRepository
- Current: 1 query per user per item to check subscription
- ✅ Good: Uses single batch lookup, no N+1
```

## Integration

Pairs with performance-analyzer agent:
```
@Agent(type="performance-analyzer")
"profile-queries shows N+1 in resolver, what's the fix?"
```

## Related Skills

- `optimize-cache-strategy` — Suggests caching to avoid repeated queries
- `analyze-test-coverage` — Ensures query optimization is tested
