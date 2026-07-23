---
name: audit-rls-enforcement
description: Audits Row-Level Security enforcement in TPR-Plattform to prevent tenant isolation breaches
---

# Skill: Audit RLS Enforcement

Tests RLS policies against production attack scenarios.

## Usage

```
/audit-rls-enforcement
```

## What This Does

1. **Verifies FORCE vs. ENABLE policy settings**
   - Checks every RLS policy is FORCE or ENABLE + non-superuser role
   - Validates personal_access_token ownership bypass
   - Confirms app_user, tpr_item, tpr_item_version, subscription all FORCE

2. **Tests context activation ordering**
   - Verifies TenantContext.activate() called before FORCE table queries
   - Checks McpConfig context extraction activates tenant
   - Validates McpAuthService activates before app_user lookup

3. **Simulates cross-tenant attacks**
   - Alice token accessing Bob's items → Should fail
   - Carol (no project role) accessing demo-shop → Should fail
   - Invalid project slug → Should return empty or 404

4. **Checks NULL context handling**
   - NULLIF wrapper in V3 migration → Tests empty string handling
   - Missing tenant context → Tests graceful degradation
   - NULL project context → Tests tenant-only resolution

5. **Validates header injection resistance**
   - Client-supplied tenant header ignored → principal.tenantId() used
   - Project slug validation → Must resolve via repo lookup
   - Authorization header extraction → Must be from Spring Security

## Expected Audit Report

```
## RLS Enforcement Audit

### Policy Configuration
✅ FORCE enabled on 7/7 tenant-scoped tables:
  - app_user
  - tpr_item
  - tpr_item_version
  - subscription
  - tpr_usage
  - role_binding
  - project (inherited from tenant)

✅ ENABLE (no FORCE) on personal_access_token
  - Reason: Initial token lookup before context
  - Mitigation: Table ownership to tpr_app role ✅

✅ Context activation verified:
  - McpAuthService.authenticate() → TenantContext.activate() ✅
  - McpConfig.contextExtractor() → TenantContext.activate() ✅
  - RestApi controllers → Spring Security auto-activates ✅

### Attack Simulation Results

#### Cross-Tenant Access
- Alice token + Bob's tenant context
  - Expected: NoSuchElementException or 403
  - Result: ✅ PASS (0 rows returned, item not in effective set)

#### Project Access Control
- Carol token + demo-shop (no project role)
  - Expected: 403 or empty effective set
  - Result: ✅ PASS (tenant-only resolution, no project items)

#### Header Injection
- Alice token with "X-TPR-Tenant-Id: <bob-tenant>"
  - Expected: Ignored, uses Alice's actual tenant
  - Result: ✅ PASS (principal.tenantId() used, not header)

#### NULL Context Handling
- Query without tenant context activation
  - Expected: 0 rows (RLS filter blocks all)
  - Result: ✅ PASS (NULLIF wrapper handles empty string)

### Findings

**Critical Issues**: 0
**Important Issues**: 0
**Recommendations**:
- ✅ All Task 7 fixes verified (commit d75b34c)
- Add periodic RLS audit to CI pipeline
- Consider Row-Security monitoring for PostgreSQL 16
```

## Test Scenarios to Cover

```sql
-- Test 1: Cross-tenant query blocked
SELECT * FROM tpr_item WHERE tenant_id = '<bob-tenant-id>';
-- Expected: 0 rows (RLS blocks)

-- Test 2: Context activation required
SET LOCAL app.current_tenant_id = '<tenant-id>';
SELECT COUNT(*) FROM project; -- Should work
RESET app.current_tenant_id;
SELECT COUNT(*) FROM project; -- Should fail or return 0

-- Test 3: NULL context string handling
SET app.current_tenant_id = '';
SELECT * FROM tpr_item;
-- Expected: 0 rows (NULLIF('', null) becomes null, RLS blocks)
```

## Related Skills

- `security-analyzer` agent — Full security audit
- `profile-queries` — Ensure RLS doesn't cause N+1 queries

## Deployment Checklist

- [ ] Run `/audit-rls-enforcement` before production deploy
- [ ] Verify all RLS policies in production DB
- [ ] Test with non-superuser role
- [ ] Confirm context activation in all code paths
