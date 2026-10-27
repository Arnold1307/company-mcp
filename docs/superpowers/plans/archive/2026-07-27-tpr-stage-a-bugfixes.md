# TPR-Platform Stage A — Bug Fixes Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Fix all 6 pre-existing test failures, close a cross-project EDITOR security bypass, and make `GET /items` filter params fail explicitly instead of silently.

**Architecture:** Four independent backend-only fixes — no migrations, no frontend changes. Tasks 1 and 2 are test-only fixes. Task 3 adds a project-role map to `TprPrincipal` (loaded at auth time) and makes `RBACAuthorizer.requireEditor` project-specific. Task 4 adds two explicit error responses to `ItemController`.

**Tech Stack:** Java 21 · Spring Boot 3.4.1 · JUnit 5 · Awaitility · Testcontainers PostgreSQL

## Global Constraints

- Java 21, Spring Boot 3.4.1 — no version changes.
- Backend tests extend `BaseIntegrationTest`, which starts a real Postgres (pgvector/pgvector:pg16) via Testcontainers and connects as the non-superuser `tpr_app` role so FORCE RLS policies are active.
- Run tests from `backend/`: `./mvnw test -Dtest=<ClassName>`.
- Commits use `feat:` prefix with `Co-Authored-By: Claude Sonnet 4.6 <noreply@anthropic.com>`.
- No merge commits.

---

### Task 1: Fix MCP Transport Test Failures (3 tests)

**Root cause:** Spring AI's Streamable HTTP transport (`WebFluxStreamableServerTransportProvider`) requires the request to carry `Accept: application/json, text/event-stream`. The three failing tests only send `Content-Type: application/json`; the server rejects them with 400 before any application logic runs.

**Files:**
- Modify: `backend/src/test/java/de/papplic/ccr/mcp/McpIntegrationTest.java`

**Interfaces:**
- Consumes: nothing from other tasks
- Produces: 3 previously-failing tests now passing — used as confidence signal before Task 2

- [ ] **Step 1: Verify current failure**

  ```bash
  cd backend && ./mvnw test -Dtest="McpIntegrationTest#transportPath_skillSearch_viaHttp+transportPath_loadSkill_viaHttp+transportPath_missingAuthHeader_returns401" -q 2>&1 | tail -5
  ```

  Expected: 3 FAILURE — `Status expected:<200 OK> but was:<400 BAD_REQUEST>` and `expected:<401> but was:<400>`.

- [ ] **Step 2: Add `Accept` header to all three transport tests**

  Open `backend/src/test/java/de/papplic/ccr/mcp/McpIntegrationTest.java`.

  Add the following import at the top of the file (after existing imports):

  ```java
  import org.springframework.http.MediaType;
  ```

  Find the three `webTestClient.post()` chains and add `.accept(MediaType.APPLICATION_JSON, MediaType.TEXT_EVENT_STREAM)` after `.header("Content-Type", "application/json")` in each.

  **`transportPath_skillSearch_viaHttp` (line ~86):**
  ```java
  webTestClient.post()
          .uri("/mcp/t/papplic/p/demo-shop")
          .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
          .header("Content-Type", "application/json")
          .accept(MediaType.APPLICATION_JSON, MediaType.TEXT_EVENT_STREAM)
          .bodyValue(mcpPayload)
          .exchange()
          .expectStatus().isOk()
          .expectBody()
          .jsonPath("$.result.content").isArray();
  ```

  **`transportPath_loadSkill_viaHttp` (line ~110):**
  ```java
  webTestClient.post()
          .uri("/mcp/t/papplic/p/demo-shop")
          .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
          .header("Content-Type", "application/json")
          .accept(MediaType.APPLICATION_JSON, MediaType.TEXT_EVENT_STREAM)
          .bodyValue(mcpPayload)
          .exchange()
          .expectStatus().isOk()
          .expectBody()
          .jsonPath("$.result.content").value(content -> assertThat(content).asString().isNotBlank());
  ```

  **`transportPath_missingAuthHeader_returns401` (line ~184):**
  ```java
  webTestClient.post()
          .uri("/mcp/t/papplic/p/demo-shop")
          .header("Content-Type", "application/json")
          .accept(MediaType.APPLICATION_JSON, MediaType.TEXT_EVENT_STREAM)
          .bodyValue(mcpPayload)
          .exchange()
          .expectStatus().isUnauthorized();
  ```

- [ ] **Step 3: Run the three transport tests**

  ```bash
  cd backend && ./mvnw test -Dtest="McpIntegrationTest#transportPath_skillSearch_viaHttp+transportPath_loadSkill_viaHttp+transportPath_missingAuthHeader_returns401" -q 2>&1 | tail -5
  ```

  Expected: `Tests run: 3, Failures: 0, Errors: 0, Skipped: 0`

- [ ] **Step 4: Run the full McpIntegrationTest suite to check nothing regressed**

  ```bash
  cd backend && ./mvnw test -Dtest=McpIntegrationTest -q 2>&1 | tail -5
  ```

  Expected: the telemetry tests still fail (addressed in Task 2), the 3 transport tests now pass.

- [ ] **Step 5: Commit**

  ```bash
  git add backend/src/test/java/de/papplic/ccr/mcp/McpIntegrationTest.java
  git commit -m "$(cat <<'EOF'
  fix: add Accept header to MCP transport tests (Streamable HTTP requires application/json, text/event-stream)

  Co-Authored-By: Claude Sonnet 4.6 <noreply@anthropic.com>
  EOF
  )"
  ```

---

### Task 2: Fix Telemetry Awaitility Test Failures (3 tests)

**Root cause:** The three failing tests call `usageRepository.count()` (JPA) from the test thread to check whether async telemetry writes landed. The test DB uses the non-superuser `tpr_app` role and FORCE RLS is active on `tpr_usage`. Because the test thread never sets `app.current_tenant_id`, the RLS policy (`tenant_id = NULLIF(current_setting(...), '')::uuid`) matches nothing — `count()` always returns 0, so the Awaitility condition never becomes true and the test times out.

Fix: inside `untilAsserted`, activate tenant context within a real transaction before querying, using `TransactionTemplate` + `TenantContext` + `JdbcTemplate` — the same pattern used in `PatAuthenticationManager` and `OAuth2CallbackController`.

**Files:**
- Modify: `backend/src/test/java/de/papplic/ccr/mcp/McpIntegrationTest.java`
- Modify: `backend/src/test/java/de/papplic/ccr/mcp/PromptSkillAdapterIntegrationTest.java`

**Interfaces:**
- Consumes: `TenantContext`, `TransactionTemplate`, `JdbcTemplate` — all already Spring beans
- Produces: 3 previously-failing telemetry tests now passing

- [ ] **Step 1: Verify current failure**

  ```bash
  cd backend && ./mvnw test -Dtest="McpIntegrationTest#telemetry_recordsSearchEvent+telemetry_recordsLoadEvent" -q 2>&1 | tail -5
  ```

  Expected: `Errors: 2` — `ConditionTimeout` (Awaitility waited 2 s, count never changed).

- [ ] **Step 2: Add `JdbcTemplate`, `TenantContext`, `TransactionTemplate` to `McpIntegrationTest`**

  Open `backend/src/test/java/de/papplic/ccr/mcp/McpIntegrationTest.java`.

  Add these three autowired fields below the existing `@Autowired` fields:

  ```java
  @Autowired JdbcTemplate jdbcTemplate;
  @Autowired de.papplic.ccr.iam.TenantContext tenantContext;
  @Autowired org.springframework.transaction.support.TransactionTemplate transactionTemplate;
  ```

  Add the import at the top:

  ```java
  import org.springframework.jdbc.core.JdbcTemplate;
  ```

- [ ] **Step 3: Replace `usageRepository.count()` with RLS-aware queries in `McpIntegrationTest`**

  Find `telemetry_recordsSearchEvent`. Replace the entire `Awaitility.await()` block with:

  ```java
  Awaitility.await()
          .atMost(Duration.ofSeconds(5))
          .pollInterval(Duration.ofMillis(100))
          .untilAsserted(() -> {
              Long count = transactionTemplate.execute(status -> {
                  tenantContext.activate(TestSeeds.TENANT_PAPPLIC);
                  return jdbcTemplate.queryForObject(
                          "SELECT COUNT(*) FROM tpr_usage WHERE tenant_id = ?",
                          Long.class, TestSeeds.TENANT_PAPPLIC);
              });
              assertThat(count).isGreaterThan(beforeCount);
          });
  ```

  Find `telemetry_recordsLoadEvent`. Replace its `Awaitility.await()` block with the identical pattern above.

  Remove the `@Autowired TprUsageRepository usageRepository;` field if it is now unused (check whether any other test in the class still uses it — if not, remove it and its import).

- [ ] **Step 4: Add `JdbcTemplate`, `TenantContext`, `TransactionTemplate` to `PromptSkillAdapterIntegrationTest`**

  Open `backend/src/test/java/de/papplic/ccr/mcp/PromptSkillAdapterIntegrationTest.java`.

  Add:

  ```java
  @Autowired JdbcTemplate jdbcTemplate;
  @Autowired de.papplic.ccr.iam.TenantContext tenantContext;
  @Autowired org.springframework.transaction.support.TransactionTemplate transactionTemplate;
  ```

  Add the import:
  ```java
  import org.springframework.jdbc.core.JdbcTemplate;
  ```

- [ ] **Step 5: Replace `usageRepository.count()` with RLS-aware query in `PromptSkillAdapterIntegrationTest`**

  Find `promptsGet_recordsLoadTelemetry`. The current `Awaitility.await()` block (around line 115):

  ```java
  Awaitility.await()
          .atMost(Duration.ofSeconds(2))
          .pollInterval(Duration.ofMillis(50))
          .untilAsserted(() -> assertThat(usageRepository.count()).isGreaterThan(beforeCount));
  ```

  Replace with:

  ```java
  Awaitility.await()
          .atMost(Duration.ofSeconds(5))
          .pollInterval(Duration.ofMillis(100))
          .untilAsserted(() -> {
              Long count = transactionTemplate.execute(status -> {
                  tenantContext.activate(TestSeeds.TENANT_PAPPLIC);
                  return jdbcTemplate.queryForObject(
                          "SELECT COUNT(*) FROM tpr_usage WHERE tenant_id = ?",
                          Long.class, TestSeeds.TENANT_PAPPLIC);
              });
              assertThat(count).isGreaterThan(beforeCount);
          });
  ```

  Remove `@Autowired TprUsageRepository usageRepository;` if now unused.

- [ ] **Step 6: Run all three telemetry tests**

  ```bash
  cd backend && ./mvnw test -Dtest="McpIntegrationTest#telemetry_recordsSearchEvent+McpIntegrationTest#telemetry_recordsLoadEvent+PromptSkillAdapterIntegrationTest#promptsGet_recordsLoadTelemetry" -q 2>&1 | tail -5
  ```

  Expected: `Tests run: 3, Failures: 0, Errors: 0, Skipped: 0`

- [ ] **Step 7: Run the full MCP suites**

  ```bash
  cd backend && ./mvnw test -Dtest="McpIntegrationTest,PromptSkillAdapterIntegrationTest" -q 2>&1 | tail -5
  ```

  Expected: `Tests run: 19, Failures: 0, Errors: 0, Skipped: 0`

- [ ] **Step 8: Commit**

  ```bash
  git add backend/src/test/java/de/papplic/ccr/mcp/McpIntegrationTest.java \
          backend/src/test/java/de/papplic/ccr/mcp/PromptSkillAdapterIntegrationTest.java
  git commit -m "$(cat <<'EOF'
  fix: fix telemetry Awaitility tests — use transactionTemplate+tenantContext to bypass FORCE RLS in test thread

  Co-Authored-By: Claude Sonnet 4.6 <noreply@anthropic.com>
  EOF
  )"
  ```

---

### Task 3: Fix RBACAuthorizer Cross-Project EDITOR Bypass

**Root cause:** `RBACAuthorizer.requireEditor(UUID projectId, TprPrincipal p)` checks whether the principal holds *any* `ROLE_EDITOR` granted authority — `projectId` is only used in the error message. Bob (EDITOR on demo-shop, VIEWER on backend-api) can POST a PROJECT-scoped item with `scopeId = backend-api-uuid` and receive 201 because he has EDITOR somewhere.

**Fix:** Add `Map<UUID, Role> projectRoles()` to `TprPrincipal` (PROJECT-scoped bindings loaded at auth time in `PatAuthenticationManager`). Update `requireEditor` to look up the specific project in the map.

**Files:**
- Modify: `backend/src/main/java/de/papplic/ccr/iam/TprPrincipal.java`
- Modify: `backend/src/main/java/de/papplic/ccr/iam/PatAuthenticationManager.java`
- Modify: `backend/src/main/java/de/papplic/ccr/config/RBACAuthorizer.java`
- Modify: `backend/src/test/java/de/papplic/ccr/portal/ItemControllerRBACTest.java`

**Interfaces:**
- Consumes: `RoleBindingRepository.findByUserIdAndScopeType(UUID, ScopeType)` — already exists (added in Stage 2)
- Produces: `TprPrincipal.projectRoles()` — `Map<UUID, Role>` — used by `RBACAuthorizer.requireEditor`

- [ ] **Step 1: Write the two new failing tests first**

  Open `backend/src/test/java/de/papplic/ccr/portal/ItemControllerRBACTest.java`.

  Add these two test methods (Bob's UUIDs are in `TestSeeds`):

  ```java
  @Test
  void createProjectScopedItem_asEditorOnWrongProject_returns403() {
      // Bob is VIEWER on backend-api — must be rejected even though he has EDITOR on demo-shop
      String body = """
              {
                  "name": "wrong-project-item",
                  "displayName": "Wrong Project Item",
                  "description": "desc",
                  "type": "TOOL",
                  "scopeType": "PROJECT",
                  "scopeId": "%s"
              }
              """.formatted(TestSeeds.PROJECT_BACKEND_API);

      client.post().uri("/api/v1/items")
              .header("Authorization", "Bearer " + TestSeeds.BOB_TOKEN)
              .header("Content-Type", "application/json")
              .bodyValue(body)
              .exchange()
              .expectStatus().isForbidden();
  }

  @Test
  void createProjectScopedItem_asEditorOnCorrectProject_returns201() {
      // Bob is EDITOR on demo-shop — must be allowed
      String body = """
              {
                  "name": "correct-project-item-%d",
                  "displayName": "Correct Project Item",
                  "description": "desc",
                  "type": "TOOL",
                  "scopeType": "PROJECT",
                  "scopeId": "%s"
              }
              """.formatted(System.nanoTime(), TestSeeds.PROJECT_DEMO_SHOP);

      client.post().uri("/api/v1/items")
              .header("Authorization", "Bearer " + TestSeeds.BOB_TOKEN)
              .header("Content-Type", "application/json")
              .bodyValue(body)
              .exchange()
              .expectStatus().isCreated();
  }
  ```

- [ ] **Step 2: Run the new tests to verify they fail correctly**

  ```bash
  cd backend && ./mvnw test -Dtest="ItemControllerRBACTest#createProjectScopedItem_asEditorOnWrongProject_returns403+ItemControllerRBACTest#createProjectScopedItem_asEditorOnCorrectProject_returns201" -q 2>&1 | tail -8
  ```

  Expected: first test returns 201 (should be 403) — this confirms the bypass exists. Second test should pass (201).

- [ ] **Step 3: Add `projectRoles` to `TprPrincipal`**

  Replace the entire content of `backend/src/main/java/de/papplic/ccr/iam/TprPrincipal.java`:

  ```java
  package de.papplic.ccr.iam;

  import org.springframework.security.core.GrantedAuthority;

  import java.util.Collection;
  import java.util.List;
  import java.util.Map;
  import java.util.UUID;

  /**
   * Authenticated principal for a PAT-authenticated request.
   *
   * <p>Carries the granted authorities (role bindings, prefixed {@code ROLE_}) so that
   * application-layer RBAC checks ({@link de.papplic.ccr.config.RBACAuthorizer}) can be
   * performed directly against the {@code @AuthenticationPrincipal} without reaching back
   * into the {@code SecurityContext}.
   *
   * <p>{@code projectRoles} contains only PROJECT-scoped bindings: {@code projectId → Role}.
   * Used by {@link de.papplic.ccr.config.RBACAuthorizer#requireEditor} to enforce
   * project-specific EDITOR checks.
   */
  public record TprPrincipal(UUID userId, UUID tenantId, String username,
                             Collection<? extends GrantedAuthority> authorities,
                             Map<UUID, Role> projectRoles) {

      public TprPrincipal {
          authorities = authorities == null ? List.of() : List.copyOf(authorities);
          projectRoles = projectRoles == null ? Map.of() : Map.copyOf(projectRoles);
      }

      public Collection<? extends GrantedAuthority> getAuthorities() {
          return authorities;
      }
  }
  ```

- [ ] **Step 4: Load project roles in `PatAuthenticationManager`**

  Open `backend/src/main/java/de/papplic/ccr/iam/PatAuthenticationManager.java`.

  Add this import:
  ```java
  import java.util.stream.Collectors;
  ```

  Find the block that builds `TprPrincipal` (currently around line 52):

  ```java
  TprPrincipal principal = new TprPrincipal(
          user.getId(), user.getTenantId(), user.getUsername(), authorities);
  ```

  Replace it with:

  ```java
  // Load PROJECT-scoped bindings for project-specific RBAC checks
  Map<UUID, Role> projectRoles = roles.stream()
          .filter(rb -> rb.getScopeType() == ScopeType.PROJECT)
          .collect(Collectors.toMap(RoleBinding::getScopeId, RoleBinding::getRole));

  TprPrincipal principal = new TprPrincipal(
          user.getId(), user.getTenantId(), user.getUsername(), authorities, projectRoles);
  ```

  Add the import for `ScopeType` if not already present:
  ```java
  import de.papplic.ccr.catalog.ScopeType;
  ```

  Note: `roles` is already loaded by the existing `roleRepo.findByUserId(user.getId())` call — this reuses that list, no extra DB query.

- [ ] **Step 5: Fix `RBACAuthorizer.requireEditor`**

  Open `backend/src/main/java/de/papplic/ccr/config/RBACAuthorizer.java`.

  Replace the entire `requireEditor` method:

  ```java
  /**
   * Requires the EDITOR role (ADMIN also satisfies it) on the specific project identified
   * by {@code projectId}. The check is performed against the project-role map in the
   * principal — loaded at authentication time from PROJECT-scoped role bindings.
   */
  public void requireEditor(UUID projectId, TprPrincipal principal) {
      Role role = principal.projectRoles().get(projectId);
      if (role == null || (role != Role.EDITOR && role != Role.ADMIN)) {
          throw new ForbiddenException(
                  "EDITOR or ADMIN role required on project " + projectId + " for this operation");
      }
  }
  ```

  Add the import for `Role`:
  ```java
  import de.papplic.ccr.iam.Role;
  ```

- [ ] **Step 6: Run the two new RBAC tests — both should pass now**

  ```bash
  cd backend && ./mvnw test -Dtest="ItemControllerRBACTest#createProjectScopedItem_asEditorOnWrongProject_returns403+ItemControllerRBACTest#createProjectScopedItem_asEditorOnCorrectProject_returns201" -q 2>&1 | tail -5
  ```

  Expected: `Tests run: 2, Failures: 0, Errors: 0, Skipped: 0`

- [ ] **Step 7: Run the full RBAC test suite**

  ```bash
  cd backend && ./mvnw test -Dtest=ItemControllerRBACTest -q 2>&1 | tail -5
  ```

  Expected: `Tests run: 10, Failures: 0, Errors: 0, Skipped: 0` (8 pre-existing + 2 new).

- [ ] **Step 8: Run the broader suite to catch any compile or runtime regressions**

  ```bash
  cd backend && ./mvnw test -Dtest="ItemControllerRBACTest,RestApiIntegrationTest,AuthenticationIntegrationTest" -q 2>&1 | tail -5
  ```

  Expected: all pass.

- [ ] **Step 9: Commit**

  ```bash
  git add backend/src/main/java/de/papplic/ccr/iam/TprPrincipal.java \
          backend/src/main/java/de/papplic/ccr/iam/PatAuthenticationManager.java \
          backend/src/main/java/de/papplic/ccr/config/RBACAuthorizer.java \
          backend/src/test/java/de/papplic/ccr/portal/ItemControllerRBACTest.java
  git commit -m "$(cat <<'EOF'
  fix: close cross-project EDITOR bypass — load project-role map into TprPrincipal at auth time

  Co-Authored-By: Claude Sonnet 4.6 <noreply@anthropic.com>
  EOF
  )"
  ```

---

### Task 4: Fix Silent GET /items Filter Failures

**Root cause:** Two silent failure modes in `ItemController.list()`:
1. `?projectSlug=unknown` — when the slug is not found, `projectId` is `null` and the `if (projectId != null)` guard silently skips filtering, returning all tenant items with no error signal.
2. `?scope=INVALID` — `i.getScopeType().name().equals("INVALID")` never matches, returning `[]` with HTTP 200.

**Fix:** Throw `NoSuchElementException` (→ 404) for unknown slug; throw `IllegalArgumentException` (→ 400) for invalid scope. Both are already caught by `GlobalExceptionHandler`.

**Files:**
- Modify: `backend/src/main/java/de/papplic/ccr/portal/ItemController.java`
- Modify: `backend/src/test/java/de/papplic/ccr/portal/RestApiIntegrationTest.java`

**Interfaces:**
- Consumes: `GlobalExceptionHandler` handles `NoSuchElementException` → 404, `IllegalArgumentException` → 400 (already in place)
- Produces: two new test scenarios

- [ ] **Step 1: Write the two failing tests first**

  Open `backend/src/test/java/de/papplic/ccr/portal/RestApiIntegrationTest.java`.

  Add these two test methods:

  ```java
  @Test
  void listItems_unknownProjectSlug_returns404() {
      client.get().uri("/api/v1/items?projectSlug=nonexistent-slug")
              .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
              .exchange()
              .expectStatus().isNotFound();
  }

  @Test
  void listItems_invalidScope_returns400() {
      client.get().uri("/api/v1/items?scope=INVALID")
              .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
              .exchange()
              .expectStatus().isBadRequest();
  }
  ```

- [ ] **Step 2: Verify the tests currently fail**

  ```bash
  cd backend && ./mvnw test -Dtest="RestApiIntegrationTest#listItems_unknownProjectSlug_returns404+RestApiIntegrationTest#listItems_invalidScope_returns400" -q 2>&1 | tail -8
  ```

  Expected: 2 FAILURE (both return 200 currently).

- [ ] **Step 3: Fix `ItemController.list()` — replace the silent `projectSlug` and `scope` handling**

  Open `backend/src/main/java/de/papplic/ccr/portal/ItemController.java`.

  Find the `list()` method. Replace lines 43–55 (the `scope` and `projectSlug` filter blocks) with:

  ```java
  if (scope != null) {
      try {
          ScopeType scopeType = ScopeType.valueOf(scope);
          items = items.stream()
                  .filter(i -> i.getScopeType() == scopeType).toList();
      } catch (IllegalArgumentException e) {
          throw new IllegalArgumentException(
                  "Invalid scope value: " + scope + ". Valid values: TENANT, PROJECT, USER");
      }
  }
  if (projectSlug != null) {
      UUID projectId = projectRepository
              .findByTenantIdAndSlug(p.tenantId(), projectSlug)
              .map(Project::getId)
              .orElseThrow(() -> new NoSuchElementException("Project not found: " + projectSlug));
      items = items.stream()
              .filter(i -> projectId.equals(i.getScopeId())).toList();
  }
  ```

  Add `NoSuchElementException` to the imports at the top if not already present:
  ```java
  import java.util.NoSuchElementException;
  ```

  The full updated `list()` method body should now look like:

  ```java
  return Mono.fromCallable(() -> {
      List<TprItem> items = itemService.findAll(p.tenantId());
      if (type != null) items = items.stream()
              .filter(i -> i.getType().name().equals(type)).toList();
      if (scope != null) {
          try {
              ScopeType scopeType = ScopeType.valueOf(scope);
              items = items.stream()
                      .filter(i -> i.getScopeType() == scopeType).toList();
          } catch (IllegalArgumentException e) {
              throw new IllegalArgumentException(
                      "Invalid scope value: " + scope + ". Valid values: TENANT, PROJECT, USER");
          }
      }
      if (projectSlug != null) {
          UUID projectId = projectRepository
                  .findByTenantIdAndSlug(p.tenantId(), projectSlug)
                  .map(Project::getId)
                  .orElseThrow(() -> new NoSuchElementException("Project not found: " + projectSlug));
          items = items.stream()
                  .filter(i -> projectId.equals(i.getScopeId())).toList();
      }
      return items.stream().map(this::toMap).toList();
  }).subscribeOn(virtualScheduler);
  ```

- [ ] **Step 4: Run the two new filter tests**

  ```bash
  cd backend && ./mvnw test -Dtest="RestApiIntegrationTest#listItems_unknownProjectSlug_returns404+RestApiIntegrationTest#listItems_invalidScope_returns400" -q 2>&1 | tail -5
  ```

  Expected: `Tests run: 2, Failures: 0, Errors: 0, Skipped: 0`

- [ ] **Step 5: Run the full RestApiIntegrationTest suite**

  ```bash
  cd backend && ./mvnw test -Dtest=RestApiIntegrationTest -q 2>&1 | tail -5
  ```

  Expected: all pass, including the pre-existing filter tests (`listItems_filteredByScope`, `listItems_filteredByProjectSlug`).

- [ ] **Step 6: Commit**

  ```bash
  git add backend/src/main/java/de/papplic/ccr/portal/ItemController.java \
          backend/src/test/java/de/papplic/ccr/portal/RestApiIntegrationTest.java
  git commit -m "$(cat <<'EOF'
  fix: GET /items returns 404 for unknown projectSlug, 400 for invalid scope

  Co-Authored-By: Claude Sonnet 4.6 <noreply@anthropic.com>
  EOF
  )"
  ```

---

### Task 5: Verify Full Suite Is Green

- [ ] **Step 1: Run the entire backend test suite**

  ```bash
  cd backend && ./mvnw test -q 2>&1 | tail -5
  ```

  Expected: `Tests run: 144, Failures: 0, Errors: 0, Skipped: 0`

  (140 pre-existing + 2 new RBAC + 2 new filter = 144 total)

- [ ] **Step 2: If any test fails, investigate before proceeding**

  The only acceptable failures at this point are flaky tests unrelated to these four fixes. If a previously-passing test now fails, diagnose the root cause before continuing.

- [ ] **Step 3: Tag the clean state**

  No action required — the commits already mark the fix boundaries. The progress ledger will record the final HEAD.
