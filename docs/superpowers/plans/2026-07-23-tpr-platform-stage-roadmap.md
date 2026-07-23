# TPR-Plattform Stage Roadmap: Stage 1 → Stage 1.1 → Stage 2

**Date:** 2026-07-23  
**Current Status:** Stage 1 code complete, test failures blocking merge  
**Overall Progress:** 37/42 tests passing (88%), blocking issues identified

---

## Executive Summary

**Stage 1** (Current): Core MCP server + REST API + RLS foundation  
**Stage 1.1** (Production Hardening): Security fixes + validation + error handling  
**Stage 2** (Angular Portal + OAuth): Frontend UI + advanced auth + dynamic skills  

**Critical Path:**
1. Fix 5 failing tests in Stage 1 (2-3 hours)
2. Merge to master
3. Complete Stage 1.1 security hardening (1-2 weeks)
4. Deploy to production
5. Begin Stage 2 planning

---

## Stage 1: Merge Blockers → Quick Wins

### Priority 1: Fix Test Failures (BLOCKING)

#### 1.1 MCP Transport Tests (3 failures)
**Issue:** `transportPath_skillSearch_viaHttp`, `transportPath_loadSkill_viaHttp`, `transportPath_missingAuthHeader_returns401` return 400 instead of expected status

**Root Cause:** JSON payload includes `"type": null` which Spring AI MCP rejects during schema validation before authentication runs

**File:** `src/test/java/de/papplic/ccr/mcp/McpIntegrationTest.java` (lines ~78-100, ~107-125, ~158-176)

**Fix:**
```java
// BEFORE (fails):
String mcpPayload = """
    {
      "jsonrpc": "2.0",
      "id": 1,
      "method": "tools/call",
      "params": {
        "name": "skill_search",
        "arguments": {"query": "style", "type": null}  // ← PROBLEM
      }
    }""";

// AFTER (passes):
String mcpPayload = """
    {
      "jsonrpc": "2.0",
      "id": 1,
      "method": "tools/call",
      "params": {
        "name": "skill_search",
        "arguments": {"query": "style"}  // ← omit type, let it default
      }
    }""";
```

**Steps:**
- [ ] Edit McpIntegrationTest.java
- [ ] Remove `"type": null` from all 3 test payloads (skill_search, load_skill, missing header)
- [ ] Run: `./mvnw test -Dtest=McpIntegrationTest`
- [ ] Verify: 11/11 MCP tests pass
- [ ] Commit: `fix: Remove explicit null from MCP test payloads`

**Effort:** 15 minutes  
**Verification:** `./mvnw test -Dtest=McpIntegrationTest`

---

#### 1.2 Telemetry Timing (2 failures)
**Issue:** `telemetry_recordsSearchEvent`, `telemetry_recordsLoadEvent` fail intermittently due to flaky `Thread.sleep(100)`

**Root Cause:** No guarantee async telemetry completes within 100ms; race condition between test assertion and DB write

**File:** `src/test/java/de/papplic/ccr/mcp/McpIntegrationTest.java` (lines ~132-146, ~149-163)

**Fix:** Replace sleep with Awaitility (part of spring-boot-starter-test)

```java
// BEFORE (flaky):
try {
    Thread.sleep(100);
} catch (InterruptedException e) {
    Thread.currentThread().interrupt();
}
long afterCount = usageRepository.count();
assertThat(afterCount).isGreaterThan(beforeCount);

// AFTER (robust):
await()
    .atMost(Duration.ofSeconds(1))
    .pollInterval(Duration.ofMillis(50))
    .untilAsserted(() -> {
        long afterCount = usageRepository.count();
        assertThat(afterCount).isGreaterThan(beforeCount);
    });
```

**Steps:**
- [ ] Add import: `import org.awaitility.Awaitility.*`
- [ ] Replace sleep logic in both telemetry tests
- [ ] Run: `./mvnw test -Dtest=McpIntegrationTest`
- [ ] Run 5 times to confirm no flakiness: `for i in {1..5}; do ./mvnw test -Dtest=McpIntegrationTest || exit 1; done`
- [ ] Commit: `fix: Replace flaky sleep with Awaitility in telemetry tests`

**Effort:** 20 minutes  
**Verification:** `./mvnw test -Dtest=McpIntegrationTest` (run multiple times)

---

### Priority 2: Update Commit d75b34c

After fixing tests, update the commit message to reflect actual test count:

**Before:** `"fix: Apply Task 7 critical and important fixes to MCP adapter... Tests: 36/36 passing"`

**After:** `"fix: Apply Task 7 critical and important fixes to MCP adapter... Tests: 42/42 passing"`

**Or squash the two fixes into one commit:**
```bash
git rebase -i HEAD~2
# Mark d75b34c as 'pick', mark test-fix commit as 'squash'
# Rewrite commit message with corrected test count
```

**Effort:** 10 minutes

---

### Priority 3: Full Test Suite Validation

**Run:** `./mvnw clean test`  
**Expected:** 42/42 passing (100%)  
**Time:** ~45 seconds (with Docker)

---

## Stage 1 → Merge Checklist

- [ ] All 5 test failures fixed
- [ ] 42/42 tests passing
- [ ] Commit message corrected
- [ ] Local branch builds: `./mvnw clean package`
- [ ] JAR works: `java -jar target/tpr-platform-*.jar` (requires Docker for Postgres)
- [ ] Code review addressed: All issues marked for Stage 1.1/Stage 2
- [ ] Git history clean: Rebase if needed, no fixup commits
- [ ] Ready for merge: `git checkout master && git merge feat/tpr-platform-stage1`

**Estimated Time:** 1-2 hours total

---

## Stage 1.1: Production Hardening

**Timeline:** 1-2 weeks  
**Goal:** Fix security findings, add validation, production-ready

### Critical Fixes (Must do before production)

#### 1.1.1 RLS Superuser Bypass (CRITICAL)
**Issue:** Default `application.yml` and `docker-compose.yml` use `POSTGRES_USER=tpr` (superuser), which bypasses all RLS policies

**File:** `src/main/resources/application.yml`, `docker-compose.yml`

**Fix:**
1. Create `tpr_app` non-superuser role in Flyway migration
2. Update `application.yml` to default to `username: tpr_app`
3. Add startup fail-fast check

```java
// New migration: V5__provision_app_role.sql
CREATE ROLE tpr_app WITH PASSWORD 'secure-password';
GRANT CONNECT ON DATABASE tpr TO tpr_app;
GRANT USAGE ON SCHEMA public TO tpr_app;
GRANT SELECT, INSERT, UPDATE, DELETE ON ALL TABLES IN SCHEMA public TO tpr_app;
```

```yaml
# application.yml
spring:
  datasource:
    username: ${SPRING_DATASOURCE_USERNAME:tpr_app}  # Change default from tpr
    password: ${SPRING_DATASOURCE_PASSWORD}
```

```java
// New startup check: config/RLSValidationConfig.java
@Component
public class RLSValidator {
    @PostConstruct
    public void validateNonSuperuser() {
        String currentUser = jdbcTemplate.queryForObject(
            "SELECT current_user", String.class);
        if ("tpr".equals(currentUser)) {
            throw new IllegalStateException(
                "Application connected as superuser 'tpr' — RLS policies are bypassed! " +
                "Set SPRING_DATASOURCE_USERNAME=tpr_app");
        }
    }
}
```

**Tests:**
- [ ] Add test: `RLSEnforcementIntegrationTest.superuserConnectionRejected()`
- [ ] Verify: Cross-tenant access blocked (alice can't see bob's items)

**Effort:** 3-4 hours  
**Commit:** `fix: Provision tpr_app non-superuser role, add RLS enforcement check`

---

#### 1.1.2 REST API Tenant Ownership Checks (CRITICAL)
**Issue:** `ItemService.findById()`, `VersionService.findById()`, `SubscriptionService.setSubscription()` have no tenant validation, only RLS

**Files:** 
- `src/main/java/de/papplic/ccr/catalog/ItemService.java`
- `src/main/java/de/papplic/ccr/catalog/VersionService.java`
- `src/main/java/de/papplic/ccr/catalog/SubscriptionService.java`

**Fix:** Add explicit tenant checks
```java
// ItemService.java
public TprItem findById(UUID itemId, UUID tenantId) {
    TprItem item = itemRepo.findById(itemId)
        .orElseThrow(() -> new ItemNotFoundException(itemId));
    
    if (!item.getTenantId().equals(tenantId)) {
        throw new ForbiddenException("Item not in caller's tenant");
    }
    return item;
}
```

**Propagate tenant context through REST endpoints:**
```java
// ItemController.java
@PutMapping("/{itemId}")
public Mono<Map<String, Object>> updateItem(
        @PathVariable UUID itemId,
        @RequestBody Map<String, String> body,
        @AuthenticationPrincipal TprPrincipal principal) {
    
    return Mono.fromCallable(() -> 
        itemService.update(itemId, principal.tenantId(), body)
    ).subscribeOn(virtualScheduler);
}
```

**Tests:**
- [ ] Add 8 tests: Cross-tenant access attempts fail with 403
- [ ] Test ItemService, VersionService, SubscriptionService

**Effort:** 4-5 hours  
**Commit:** `fix: Add explicit tenant ownership checks in catalog services`

---

#### 1.1.3 RBAC Enforcement (CRITICAL for write endpoints)
**Issue:** Roles loaded but never checked; spec requires ADMIN/EDITOR/VIEWER authorization

**Files:** 
- `src/main/java/de/papplic/ccr/portal/*Controller.java` (all write endpoints)
- New file: `src/main/java/de/papplic/ccr/config/RBACAuthorizer.java`

**Fix:** Add role checks to write operations
```java
// New: RBACAuthorizer.java
@Component
public class RBACAuthorizer {
    public void requireAdmin(UUID tenantId, TprPrincipal principal) {
        boolean isAdmin = principal.getAuthorities().stream()
            .map(GrantedAuthority::getAuthority)
            .anyMatch(a -> a.equals("ROLE_ADMIN"));
        if (!isAdmin) {
            throw new ForbiddenException("Requires ADMIN role on tenant");
        }
    }
    
    public void requireEditorOnProject(UUID projectId, TprPrincipal principal) {
        // Check role_binding for EDITOR role on projectId
    }
}

// ItemController.java
@PostMapping
public Mono<Map<String, Object>> create(
        @RequestBody Map<String, String> body,
        @AuthenticationPrincipal TprPrincipal principal) {
    rbacAuthorizer.requireAdmin(principal.tenantId(), principal);
    return ...;
}
```

**Tests:**
- [ ] Add 5 tests: Carol (no roles) cannot create/publish items
- [ ] Add 5 tests: Bob (EDITOR on demo-shop) can write only demo-shop items
- [ ] Add 5 tests: Alice (ADMIN on tenant) can write any item

**Effort:** 5-6 hours  
**Commit:** `feat: Implement RBAC authorization for write endpoints`

---

### Important Fixes (Should do before production)

#### 1.1.4 REST API Request Validation
**Issue:** No validation on request bodies; invalid enums throw 500 instead of 400

**File:** `src/main/java/de/papplic/ccr/portal/*Controller.java`

**Fix:** Create DTOs with Bean Validation
```java
// New: dto/CreateItemRequest.java
@Data
public class CreateItemRequest {
    @NotBlank
    private String name;
    
    @NotBlank
    private String displayName;
    
    @NotNull
    @Pattern(regexp = "^(TOOL|PROMPT|RESOURCE)$")
    private String type;
    
    @NotNull
    @Pattern(regexp = "^(PFLICHT|STANDARD|OPTIONAL)$")
    private String enforcement;
}

// ItemController.java
@PostMapping
public Mono<Map<String, Object>> create(
        @Valid @RequestBody CreateItemRequest request,
        @AuthenticationPrincipal TprPrincipal principal) {
    return ...;
}
```

**Tests:**
- [ ] Invalid type returns 400 (not 500)
- [ ] Missing required field returns 400
- [ ] Invalid enum value returns 400

**Effort:** 3-4 hours  
**Commit:** `feat: Add request validation DTOs with Bean Validation`

---

#### 1.1.5 GlobalExceptionHandler Completeness
**Issue:** Missing catch-alls for generic exceptions, constraint violations

**File:** `src/main/java/de/papplic/ccr/portal/GlobalExceptionHandler.java`

**Fix:** Add handlers
```java
@ExceptionHandler(ConstraintViolationException.class)
public ResponseEntity<?> handleValidation(ConstraintViolationException e) {
    return ResponseEntity.badRequest().body(
        Map.of("error", "Validation failed",
               "details", e.getConstraintViolations().stream()
                   .map(ConstraintViolation::getMessage)
                   .collect(toList())));
}

@ExceptionHandler(Exception.class)
public ResponseEntity<?> handleGenericException(Exception e) {
    logger.error("Unexpected error", e);
    return ResponseEntity.internalServerError().body(
        Map.of("error", "Internal server error",
               "requestId", MDC.get("requestId")));
}
```

**Tests:**
- [ ] Constraint violations return 400
- [ ] Unexpected exceptions return 500 with generic message (no internal details)

**Effort:** 2 hours  
**Commit:** `fix: Complete GlobalExceptionHandler with all exception types`

---

### Medium Fixes (Can defer to Stage 2, but recommended)

#### 1.1.6 Cross-Tenant Metadata Endpoints
**Issue:** `GET /api/v1/tenants/{slug}` reads any tenant without authorization check

**Fix:** Activate RLS or explicit tenant check
```java
@GetMapping("/{slug}")
public Mono<Map<String, Object>> getTenant(
        @PathVariable String slug,
        @AuthenticationPrincipal TprPrincipal principal) {
    
    return Mono.fromCallable(() -> {
        TenantContext.activate(principal.tenantId());
        Tenant tenant = tenantService.findBySlug(slug);
        if (!tenant.getId().equals(principal.tenantId())) {
            throw new ForbiddenException(...);
        }
        return tenant;
    }).subscribeOn(virtualScheduler);
}
```

**Effort:** 1-2 hours  
**Commit:** `fix: Scope tenant metadata endpoint to caller's tenant`

---

### Testing & Validation (1.1)

#### Load Testing
```bash
# Simulate concurrent writes to test cache invalidation
./mvnw test -Dtest=LoadTest -DloadTestEnabled=true
```

#### Security Audit
- [ ] Run `/audit-rls-enforcement` skill (verify RLS now active)
- [ ] Test cross-tenant access (should fail)
- [ ] Test RBAC (unauthorized roles blocked)
- [ ] Test input validation (malformed requests rejected)

#### Documentation Updates
- [ ] Update CLAUDE.md: RLS now enforced with tpr_app role
- [ ] Update CLAUDE.md: RBAC now enforced
- [ ] Update deployment guide: Environment variables required
- [ ] Add troubleshooting section

---

## Stage 1.1 Merge Checklist

- [ ] All RLS fixes applied (tpr_app role, startup check)
- [ ] All tenant checks added (ItemService, VersionService, SubscriptionService)
- [ ] RBAC enforcement implemented
- [ ] Request validation added
- [ ] GlobalExceptionHandler complete
- [ ] 50+ new tests added (all green)
- [ ] Security audit passes: `/audit-rls-enforcement`
- [ ] Load test completed (cache invalidation under concurrent writes)
- [ ] Documentation updated
- [ ] Final code review: all green
- [ ] Ready for production deployment

**Estimated Timeline:** 1-2 weeks (with 1 developer full-time)

---

## Stage 2: Angular Portal + OAuth2 + Dynamic Skills

**Timeline:** 4-6 weeks  
**Dependencies:** Stage 1 (merged), Stage 1.1 (production hardened)

### Scope

1. **Angular Portal** (Weeks 1-2)
   - Login page (OAuth2/OIDC)
   - Dashboard (items, versions, subscriptions)
   - Admin panel (role management)
   - Item CRUD UI

2. **OAuth2 Integration** (Weeks 2-3)
   - Entra ID (Azure AD) configuration
   - Token refresh flow
   - OIDC discovery
   - Logout + session management

3. **Dynamic Skills** (Weeks 3-4)
   - Prompts as MCP resources
   - Resources as MCP tools
   - Dynamic skill registration
   - Claude integration (prompts/resources in Claude)

4. **Advanced Features** (Weeks 4-6)
   - Search with pgvector embeddings
   - Skill recommendations
   - Usage analytics dashboard
   - Performance optimizations (cache tuning, N+1 fixes)

### Estimated Tasks

| Task | Estimate | Dependencies |
|------|----------|--------------|
| Portal bootstrap (Nx, Angular 18, routing) | 5 days | Stage 1 |
| OAuth2 setup (Entra ID, Spring Security) | 4 days | Stage 1 |
| Login/logout flows | 3 days | OAuth2 done |
| Dashboard + CRUD | 5 days | Portal bootstrap |
| Admin panel + role management | 4 days | RBAC from Stage 1.1 |
| Prompts as MCP resources | 3 days | Portal done |
| Resources as MCP tools | 3 days | Portal done |
| Search + pgvector | 5 days | Portal + prompts/resources |
| Performance optimizations | 4 days | Search done |
| Testing + QA | 5 days | All features done |

**Total:** ~41 days (6 weeks with some parallelization)

---

## Dependency Graph

```
Stage 1 (Current)
  ├─ Tests: 42/42 passing
  ├─ Spec: 100% complete
  ├─ Code review: Issues → Stage 1.1
  └─ Status: Merge-ready after test fixes

  ↓
  
Stage 1.1 (Production Hardening)
  ├─ Fix RLS superuser bypass
  ├─ Add tenant ownership checks
  ├─ Implement RBAC enforcement
  ├─ Add request validation
  ├─ Complete error handling
  ├─ Tests: 50+ new tests
  └─ Status: Deploy-ready

  ↓
  
Stage 2 (Angular Portal)
  ├─ Frontend: Angular 18 + OAuth2
  ├─ Backend: Dynamic skills, pgvector search
  ├─ Integration: Claude prompts/resources
  ├─ Analytics: Usage dashboard
  └─ Status: Enhanced platform
```

---

## Git Workflow

### Stage 1 (Today)
```bash
# On feat/tpr-platform-stage1
git fix test failures (1-2 hours)
git test (42/42 pass)
git checkout master
git merge feat/tpr-platform-stage1
git tag stage-1-release-20260723
```

### Stage 1.1 (Next 1-2 weeks)
```bash
git checkout -b feat/tpr-platform-stage-1.1 master
# Implement security fixes, validation, RBAC
# 50+ tests added, all green
git checkout master
git merge feat/tpr-platform-stage-1.1
git tag stage-1.1-production-ready-20260807
```

### Stage 2 (4-6 weeks after Stage 1.1)
```bash
git checkout -b feat/tpr-platform-stage-2 master
# Angular portal, OAuth2, dynamic skills
# Estimated 41 task-days
git checkout master
git merge feat/tpr-platform-stage-2
git tag stage-2-release-20260918
```

---

## Risk Mitigation

### Stage 1 → Merge
**Risk:** Test failures prevent merge  
**Mitigation:** Fix tests (already identified), retest thoroughly  
**Owner:** You (1-2 hours)

### Stage 1.1 → Production
**Risk:** Missing RBAC or tenant checks  
**Mitigation:** Add 50+ tests, security audit, load test  
**Owner:** Development team (1-2 weeks)

### Stage 2 → Angular Portal
**Risk:** OAuth2 integration complexity  
**Mitigation:** Use Spring Boot OAuth2 starter, Entra ID samples  
**Owner:** Development team (2-3 weeks on OAuth2 portion)

---

## Success Criteria

**Stage 1 (This week):**
- ✅ 42/42 tests passing
- ✅ Merged to master
- ✅ All Critical code review issues resolved

**Stage 1.1 (Next 2 weeks):**
- ✅ RLS enforced (tpr_app non-superuser)
- ✅ Tenant checks in place (no cross-tenant access)
- ✅ RBAC enforced (roles matter)
- ✅ Request validation (400 for bad input, not 500)
- ✅ 50+ new tests (all green)
- ✅ Security audit passes
- ✅ Production-deployable

**Stage 2 (4-6 weeks after 1.1):**
- ✅ Angular portal with login
- ✅ OAuth2 integration (Entra ID)
- ✅ Prompts/resources in Claude
- ✅ Search with embeddings
- ✅ Analytics dashboard
- ✅ Performance optimizations (N+1 fixes, cache tuning)

---

## Next Steps

**Today:**
1. Fix 5 failing tests (1-2 hours)
2. Verify 42/42 passing
3. Merge to master
4. Tag: `stage-1-ready-20260723`

**This week:**
1. Plan Stage 1.1 sprint (pick security fixes)
2. Estimate timeline (1-2 weeks)
3. Assign ownership
4. Start RLS/RBAC implementation

**Next week:**
1. Complete Stage 1.1 (production hardening)
2. Security audit + load test
3. Document deployment steps
4. Tag: `stage-1.1-production-ready`

**In 2 weeks:**
1. Deploy to production (Stage 1.1)
2. Monitor and validate
3. Plan Stage 2 (Angular + OAuth2)
4. Begin Stage 2 implementation

---

**Created by:** Claude Code  
**Date:** 2026-07-23  
**Status:** Ready for review and execution
