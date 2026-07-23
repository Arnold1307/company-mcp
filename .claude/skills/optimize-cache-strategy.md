---
name: optimize-cache-strategy
description: Analyzes and improves caching strategy for resolver, tokens, and items
---

# Skill: Optimize Cache Strategy

Evaluates current cache effectiveness and suggests improvements.

## Usage

```
/optimize-cache-strategy
```

## What This Does

1. **Analyzes resolver cache (5-minute TTL)**
   - Current: Per-user-project cache key
   - Checks: Cache hit ratio, TTL appropriateness
   - Suggests: Multi-tier caching strategy

2. **Evaluates PAT token caching**
   - Current: No explicit token cache (DB lookup each request)
   - Suggests: Spring Security auth cache, token metadata cache
   - Impact: Reduce PAT lookups on high-traffic MCP endpoints

3. **Reviews item/subscription caching**
   - Current: No explicit cache (resolver is the cache)
   - Suggests: Cache published versions per tenant
   - Impact: Avoid re-querying published items

4. **Measures cache efficiency**
   - Calculates: Hit rate, memory usage, invalidation frequency
   - Identifies: Over-cached vs. under-cached data
   - Recommends: TTL tuning per cache layer

## Expected Output

```
## Cache Strategy Analysis

### Resolver Cache (5-minute TTL)
- Key: {tenantId}:{userId}:{projectId}
- Hit rate: Estimated 65-75% (typical)
- Size: 100-500 entries (varies by tenant)
- TTL evaluation: ✅ Appropriate for most use cases
  - Suggestion: Add manual invalidation on subscription changes

### PAT Token Cache (Not Implemented)
- Current: Full DB lookup per request
- ❌ Inefficiency: 50+ DB queries per 1000 MCP requests
- Recommendation: Add Spring Security auth cache
  - Cache: Token hash → principal (24-hour TTL)
  - Impact: Reduce PAT queries by 90%
  - Memory: ~1KB per active token × num_users

### Multi-Tier Strategy
1. L1 Cache: Resolver output (5 min, in-memory)
2. L2 Cache: PAT tokens (24 hours, Redis optional)
3. L3 Cache: Published items (1 hour, invalidate on publish)
  - Benefit: Reduce resolver dependency queries by 30%
```

## Cache Invalidation Events

Automatic invalidation triggers:
- Subscription change → Invalidate resolver cache for user
- Item publish → Invalidate resolver cache for affected tenants
- PAT revocation → Invalidate token cache
- Role change → Invalidate resolver cache for affected users

## Related Skills

- `profile-queries` — Identifies cache candidates
- `analyze-test-coverage` — Ensures cache invalidation is tested

## Configuration Example

```yaml
spring:
  cache:
    type: caffeine
    caffeine:
      spec: "maximumSize=1000,expireAfterWrite=5m"
  tpr:
    cache:
      resolver:
        ttl-minutes: 5
        max-entries: 1000
      tokens:
        ttl-hours: 24
        max-entries: 5000
```
