# TPR-Platform Stage A — Bug Fixes & Hardening Design Spec

**Date:** 2026-07-27
**Branch:** `feat/tpr-stage-a-bugfixes`
**Status:** Approved

---

## Goal

Close six pre-existing test failures, fix a cross-project RBAC security bypass, and make the `GET /items` filter parameters fail explicitly instead of silently. No new features — pure correctness.

---

## Scope

Backend-only changes. Four independent fixes, all on existing code.

---

## 1. Fix MCP Transport Test Failures (3 tests)

**Files:**
- `backend/src/test/java/de/papplic/ccr/mcp/McpIntegrationTest.java`

**Root cause:** Three test JSON payloads include `"type": null` in the `arguments` object sent to the MCP endpoint. Spring AI's MCP schema validation rejects `null` for a field that expects a string enum value — this runs before authentication, so the 401 test receives 400 instead, and the 200 tests also receive 400.

**Fix:** Remove `"type": null` from all three test payloads. The `type` parameter is optional in the `skill_search` tool definition; omitting it entirely is valid and lets requests reach the authentication layer.

**Affected tests:**
- `transportPath_skillSearch_viaHttp` — remove `"type": null` from arguments
- `transportPath_loadSkill_viaHttp` — remove `"type": null` from arguments
- `transportPath_missingAuthHeader_returns401` — remove `"type": null` from arguments

**Verification:** All 11 `McpIntegrationTest` tests pass.

---

## 2. Fix Telemetry Awaitility Test Failures (3 tests)

**Files:**
- `backend/src/test/java/de/papplic/ccr/mcp/McpIntegrationTest.java`
- `backend/src/test/java/de/papplic/ccr/mcp/PromptSkillAdapterIntegrationTest.java`

**Root cause:** `Thread.sleep(100)` is used to wait for async telemetry writes to PostgreSQL. 100 ms is too short under CI load, causing a race condition between the test assertion and the background DB write.

**Fix:** Replace every `Thread.sleep(100)` / `Thread.sleep(200)` assertion with Awaitility polling. Pattern already used in `RestApiIntegrationTest`:

```java
await().atMost(5, SECONDS)
       .pollInterval(100, MILLISECONDS)
       .until(() -> jdbcTemplate.queryForObject(
           "SELECT COUNT(*) FROM tpr_usage WHERE ...", Long.class) > 0);
```

**Affected tests:**
- `McpIntegrationTest.telemetry_recordsSearchEvent`
- `McpIntegrationTest.telemetry_recordsLoadEvent`
- `PromptSkillAdapterIntegrationTest.promptsGet_recordsLoadTelemetry`

**Dependencies:** Awaitility is already on the test classpath (used in `RestApiIntegrationTest`).

**Verification:** All 3 telemetry tests pass consistently across 3 runs.

---

## 3. Fix RBACAuthorizer Cross-Project EDITOR Bypass

**Files:**
- `backend/src/main/java/de/papplic/ccr/iam/TprPrincipal.java`
- `backend/src/main/java/de/papplic/ccr/iam/PatAuthenticationManager.java`
- `backend/src/main/java/de/papplic/ccr/config/RBACAuthorizer.java`
- `backend/src/test/java/de/papplic/ccr/portal/ItemControllerRBACTest.java`

**Root cause:** `RBACAuthorizer.requireEditor(UUID projectId, TprPrincipal p)` currently checks whether the principal holds *any* `ROLE_EDITOR` granted authority — the `projectId` argument is used only for the error message. Bob (EDITOR on demo-shop, VIEWER on backend-api) can POST a PROJECT-scoped item with `scopeId = backend-api-uuid` and receive 201 because he has EDITOR *somewhere*.

**Fix — three-part:**

### 3.1 TprPrincipal — add project role map

Add `Map<UUID, Role> projectRoles()` to the record. Contains only PROJECT-scoped bindings.

```java
public record TprPrincipal(
    UUID userId,
    UUID tenantId,
    String username,
    String authType,
    Collection<GrantedAuthority> authorities,
    Map<UUID, Role> projectRoles          // NEW
) implements Authentication { ... }
```

### 3.2 PatAuthenticationManager — load project roles at auth time

After loading the user, query all PROJECT-scoped `RoleBinding` rows for that user and build the map:

```java
List<RoleBinding> projectBindings = roleBindingRepository
    .findByUserIdAndScopeType(userId, ScopeType.PROJECT);
Map<UUID, Role> projectRoles = projectBindings.stream()
    .collect(Collectors.toMap(RoleBinding::getScopeId, RoleBinding::getRole));
```

Pass `projectRoles` to the `TprPrincipal` constructor. One extra query per authenticated request — acceptable given auth happens once per request.

### 3.3 RBACAuthorizer — project-specific check

```java
public void requireEditor(UUID projectId, TprPrincipal p) {
    Role role = p.projectRoles().get(projectId);
    if (role == null || (role != Role.EDITOR && role != Role.ADMIN)) {
        throw new ForbiddenException(
            "EDITOR or ADMIN role required on project " + projectId);
    }
}
```

`requireAdmin(tenantId, p)` is unchanged — it checks the TENANT-level granted authority.

### 3.4 Tests

Add to `ItemControllerRBACTest`:

- `createProjectScopedItem_asEditorOnWrongProject_returns403` — Bob POSTs with `scopeType=PROJECT, scopeId=backend-api-uuid` → 403 (Bob is VIEWER on backend-api)
- `createProjectScopedItem_asEditorOnCorrectProject_returns201` — Bob POSTs with `scopeType=PROJECT, scopeId=demo-shop-uuid` → 201 (Bob is EDITOR on demo-shop)

**Verification:** All `ItemControllerRBACTest` tests pass (9 total after new ones added).

---

## 4. Fix Silent GET /items Filter Failures

**Files:**
- `backend/src/main/java/de/papplic/ccr/portal/ItemController.java`
- `backend/src/test/java/de/papplic/ccr/portal/RestApiIntegrationTest.java`

**Root cause:**

- `?projectSlug=unknown`: when `ProjectRepository.findByTenantIdAndSlug` returns empty, `projectId` is `null` and the filter guard `if (projectId != null)` silently skips filtering — caller gets all tenant items with no indication the parameter was meaningless.
- `?scope=INVALID`: the in-memory stream filter `i.getScopeType().name().equals("INVALID")` matches nothing and returns `[]` with HTTP 200 — caller gets no feedback that the value was invalid.

**Fix:**

```java
// projectSlug: 404 when project not found
if (projectSlug != null) {
    UUID projectId = projectRepository
        .findByTenantIdAndSlug(p.tenantId(), projectSlug)
        .map(Project::getId)
        .orElseThrow(() -> new NoSuchElementException("Project not found: " + projectSlug));
    items = items.stream()
        .filter(i -> projectId.equals(i.getScopeId()))
        .toList();
}

// scope: 400 when value not a valid ScopeType name
if (scope != null) {
    try {
        ScopeType scopeType = ScopeType.valueOf(scope);
        items = items.stream()
            .filter(i -> i.getScopeType() == scopeType)
            .toList();
    } catch (IllegalArgumentException e) {
        throw new IllegalArgumentException("Invalid scope value: " + scope +
            ". Valid values: TENANT, PROJECT, USER");
    }
}
```

`NoSuchElementException` (→ 404) and `IllegalArgumentException` (→ 400) are already caught by `GlobalExceptionHandler` — no custom exception classes needed.

### Tests

Add to `RestApiIntegrationTest`:

- `listItems_unknownProjectSlug_returns404` — `GET /items?projectSlug=nonexistent` → 404
- `listItems_invalidScope_returns400` — `GET /items?scope=INVALID` → 400

**Verification:** Both new tests pass; existing filter tests unchanged.

---

## 5. Test Coverage Summary

| Fix | New Tests | Suite |
|-----|-----------|-------|
| MCP transport | 0 (fixing existing) | McpIntegrationTest |
| Awaitility timing | 0 (fixing existing) | McpIntegrationTest, PromptSkillAdapterIntegrationTest |
| RBAC bypass | 2 new | ItemControllerRBACTest |
| Silent filters | 2 new | RestApiIntegrationTest |

**Target:** 140/140 backend tests pass (was 134/140).

---

## 6. Non-Goals

- No frontend changes
- No new API endpoints
- No changes to RLS policies or Flyway migrations
- No changes to `requireAdmin` logic (TENANT-level auth is correct)
- No changes to the subscription, version, or token controllers
