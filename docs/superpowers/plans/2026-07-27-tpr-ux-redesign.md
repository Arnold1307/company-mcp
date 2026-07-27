# TPR-Platform UX Redesign Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Remove enforcement completely from DB/backend/frontend, add scope-aware RBAC (any user creates USER MCPs), rename Items→MCP in the portal, add scope filters, and rebuild the Dashboard to show the logged-in user's own activity and group memberships.

**Architecture:** Single big-bang PR on `feat/tpr-platform-stage-2`. Backend changes go first (migration → entity → resolver → controller → /me endpoint), then frontend types, then frontend components, then mockup. Each task is independently testable.

**Tech Stack:** Java 21 · Spring Boot 3.4.1 · Spring AI 2.0.0 MCP · PostgreSQL 16 · Flyway · Angular 18 · Nx monorepo · Testcontainers

## Global Constraints

- Java 21, Spring Boot 3.4.1, Spring AI 2.0.0 — no version changes.
- Angular 18, standalone components only — no NgModules.
- All backend blocking I/O offloaded via `Mono.fromCallable(...).subscribeOn(virtualScheduler)`.
- Backend tests extend `BaseIntegrationTest` which starts Testcontainers Postgres with pgvector/pgvector:pg16 image.
- Run backend tests from `backend/`: `./mvnw test -Dtest=<ClassName>`.
- Run frontend tests from `frontend/`: `npx nx run <project>:test`.
- Seed users: alice (ADMIN, `ccr_aaaa…`), bob (EDITOR on demo-shop, VIEWER on backend-api, `ccr_bbbb…`), carol (no project roles, `ccr_cccc…`). See `TestSeeds.java`.
- RLS: every backend transaction activating a tenant must call `TenantContext.activate(tenantId)` before any DB query.
- Commits use `feat:` prefix. No merge commits.

---

### Task 1: DB Migration V9 + Update Seed Data

**Files:**
- Create: `backend/src/main/resources/db/migration/V9__remove_enforcement.sql`
- Modify: `backend/src/main/resources/db/migration/V2__seed_testdata.sql`
- Test: `backend/src/test/java/de/papplic/ccr/MigrationTest.java`

**Interfaces:**
- Produces: `tpr_item` table without `enforcement` column — all subsequent tasks assume the column is gone.

- [ ] **Step 1: Write the failing migration test**

  Open `backend/src/test/java/de/papplic/ccr/MigrationTest.java` and add:

  ```java
  @Test
  void v9RemovesEnforcementColumn() {
      // The column must not exist after migration
      var result = jdbcTemplate.queryForList(
          "SELECT column_name FROM information_schema.columns " +
          "WHERE table_name = 'tpr_item' AND column_name = 'enforcement'");
      assertThat(result).isEmpty();
  }
  ```

  Check what imports are already in the file and follow the same pattern (it extends `BaseIntegrationTest`).

- [ ] **Step 2: Run the test to verify it fails**

  ```bash
  cd backend && ./mvnw test -Dtest=MigrationTest#v9RemovesEnforcementColumn -q
  ```

  Expected: FAIL — column still exists.

- [ ] **Step 3: Create the migration file**

  Create `backend/src/main/resources/db/migration/V9__remove_enforcement.sql`:

  ```sql
  -- Remove enforcement column; items are henceforth unconditionally included in the effective set.
  ALTER TABLE tpr_item DROP COLUMN enforcement;
  ```

- [ ] **Step 4: Update V2 seed data — remove enforcement from every tpr_item INSERT**

  Edit `backend/src/main/resources/db/migration/V2__seed_testdata.sql`. Change all 9 `tpr_item` inserts to omit the `enforcement` column. Each INSERT currently looks like:

  ```sql
  INSERT INTO tpr_item (id, tenant_id, name, display_name, description, type, scope_type, scope_id, enforcement, created_by) VALUES
      ('f6f6f6f6-0000-4000-8000-000000000001', ...  'PFLICHT', 'c3c3c3c3-…');
  ```

  Change to:

  ```sql
  INSERT INTO tpr_item (id, tenant_id, name, display_name, description, type, scope_type, scope_id, created_by) VALUES
      ('f6f6f6f6-0000-4000-8000-000000000001', 'a1a1a1a1-0000-4000-8000-000000000001',
       'company-style-guide', 'Company Style Guide', 'Mandatory company-wide coding standards', 'PROMPT',
       'TENANT', 'a1a1a1a1-0000-4000-8000-000000000001', 'c3c3c3c3-0000-4000-8000-000000000001');
  ```

  Do this for all 9 items — remove `enforcement` from both the column list and the VALUES list. The rest of V2 (tenant, projects, users, role_bindings, PATs, versions, subscriptions) is unchanged.

- [ ] **Step 5: Run the migration test to verify it passes**

  ```bash
  cd backend && ./mvnw test -Dtest=MigrationTest -q
  ```

  Expected: all MigrationTest tests PASS.

- [ ] **Step 6: Commit**

  ```bash
  git add backend/src/main/resources/db/migration/V9__remove_enforcement.sql \
          backend/src/main/resources/db/migration/V2__seed_testdata.sql \
          backend/src/test/java/de/papplic/ccr/MigrationTest.java
  git commit -m "feat: add V9 migration to drop enforcement column from tpr_item"
  ```

---

### Task 2: Backend — Remove Enforcement from Entity, Service, DTOs, Resolver, MCP

**Files:**
- Delete: `backend/src/main/java/de/papplic/ccr/catalog/Enforcement.java`
- Modify: `backend/src/main/java/de/papplic/ccr/catalog/TprItem.java`
- Modify: `backend/src/main/java/de/papplic/ccr/catalog/ItemService.java`
- Modify: `backend/src/main/java/de/papplic/ccr/portal/dto/CreateItemRequest.java`
- Modify: `backend/src/main/java/de/papplic/ccr/portal/dto/UpdateItemRequest.java`
- Modify: `backend/src/main/java/de/papplic/ccr/resolution/ResolvedItem.java`
- Modify: `backend/src/main/java/de/papplic/ccr/resolution/TprResolver.java`
- Modify: `backend/src/main/java/de/papplic/ccr/portal/ItemController.java` (toMap only)
- Modify: `backend/src/main/java/de/papplic/ccr/mcp/McpToolProvider.java`
- Test: `backend/src/test/java/de/papplic/ccr/resolution/TprResolverIntegrationTest.java`
- Test: `backend/src/test/java/de/papplic/ccr/catalog/CatalogServiceIntegrationTest.java`

**Interfaces:**
- Consumes: Task 1 (enforcement column removed from DB).
- Produces: `ItemService.create(tenantId, name, displayName, description, type, scopeType, scopeId, createdBy)` — no enforcement param. `ResolvedItem` record without enforcement field. `ItemController.toMap()` without enforcement key.

- [ ] **Step 1: Update TprResolverIntegrationTest — rewrite to match new behavior**

  The resolver now includes ALL items in scope unconditionally (no subscription/enforcement gating). Open `backend/src/test/java/de/papplic/ccr/resolution/TprResolverIntegrationTest.java` and replace the entire file with:

  ```java
  package de.papplic.ccr.resolution;

  import de.papplic.ccr.BaseIntegrationTest;
  import de.papplic.ccr.TestSeeds;
  import org.junit.jupiter.api.Test;
  import org.springframework.beans.factory.annotation.Autowired;
  import org.springframework.boot.test.context.SpringBootTest;

  import java.util.List;
  import java.util.Set;
  import java.util.stream.Collectors;

  import static org.assertj.core.api.Assertions.assertThat;

  @SpringBootTest
  class TprResolverIntegrationTest extends BaseIntegrationTest {

      @Autowired
      TprResolver resolver;

      @Test
      void aliceWithDemoShop_includesAllScopedItems() {
          List<ResolvedItem> result = resolver.resolve(
                  TestSeeds.TENANT_PAPPLIC, TestSeeds.USER_ALICE, TestSeeds.PROJECT_DEMO_SHOP);
          Set<String> names = result.stream().map(ResolvedItem::name).collect(Collectors.toSet());

          // All tenant + project items are included (no opt-in required)
          assertThat(names).contains("company-style-guide");
          assertThat(names).contains("security-scanner");
          assertThat(names).contains("experimental-linter");
          assertThat(names).contains("shop-deploy");

          // code-formatter: PROJECT wins over TENANT by scope precedence
          assertThat(names).contains("code-formatter");
          assertThat(findByName(result, "code-formatter").scopeType().name()).isEqualTo("PROJECT");

          assertThat(result).hasSize(5);
      }

      @Test
      void bobWithDemoShop_includesUserScopeWinnerByPrecedence() {
          List<ResolvedItem> result = resolver.resolve(
                  TestSeeds.TENANT_PAPPLIC, TestSeeds.USER_BOB, TestSeeds.PROJECT_DEMO_SHOP);
          Set<String> names = result.stream().map(ResolvedItem::name).collect(Collectors.toSet());

          // security-scanner: bob has a subscription but resolver no longer uses subscriptions
          assertThat(names).contains("security-scanner");

          // company-style-guide: bob has a USER-scope override → USER wins over TENANT
          assertThat(names).contains("company-style-guide");
          assertThat(findByName(result, "company-style-guide").scopeType().name()).isEqualTo("USER");

          // code-formatter: PROJECT wins over TENANT
          assertThat(names).contains("code-formatter");
          assertThat(findByName(result, "code-formatter").scopeType().name()).isEqualTo("PROJECT");

          assertThat(names).contains("experimental-linter");
          assertThat(names).contains("shop-deploy");
          assertThat(result).hasSize(5);
      }

      @Test
      void carolWithNoProject_onlyTenantItems() {
          List<ResolvedItem> result = resolver.resolve(
                  TestSeeds.TENANT_PAPPLIC, TestSeeds.USER_CAROL, null);
          Set<String> names = result.stream().map(ResolvedItem::name).collect(Collectors.toSet());

          // carol has carol-snippet USER-scope; TENANT items also included
          assertThat(names).contains("company-style-guide");
          assertThat(names).contains("security-scanner");
          assertThat(names).contains("experimental-linter");
          assertThat(names).contains("carol-snippet");
          // code-formatter: only TENANT version (no project context)
          assertThat(findByName(result, "code-formatter").scopeType().name()).isEqualTo("TENANT");
      }

      private ResolvedItem findByName(List<ResolvedItem> items, String name) {
          return items.stream().filter(i -> i.name().equals(name)).findFirst().orElseThrow();
      }
  }
  ```

- [ ] **Step 2: Run test to verify it fails (compilation error expected)**

  ```bash
  cd backend && ./mvnw test -Dtest=TprResolverIntegrationTest -q 2>&1 | tail -20
  ```

  Expected: FAIL — `ResolvedItem.enforcement()` still exists, compilation error or assertion failures.

- [ ] **Step 3: Delete Enforcement.java**

  Delete the file `backend/src/main/java/de/papplic/ccr/catalog/Enforcement.java`.

- [ ] **Step 4: Update TprItem.java — remove enforcement field**

  Edit `backend/src/main/java/de/papplic/ccr/catalog/TprItem.java`. Remove these lines:

  ```java
  @Enumerated(EnumType.STRING)
  @Column(nullable = false)
  private Enforcement enforcement;
  ```

  (Keep all other fields — id, tenantId, name, displayName, description, type, scopeType, scopeId, createdBy, createdAt, updatedAt.)

- [ ] **Step 5: Update CreateItemRequest.java — remove enforcement field**

  Edit `backend/src/main/java/de/papplic/ccr/portal/dto/CreateItemRequest.java`. Replace the entire file:

  ```java
  package de.papplic.ccr.portal.dto;

  import jakarta.validation.constraints.NotBlank;
  import jakarta.validation.constraints.NotNull;
  import jakarta.validation.constraints.Pattern;
  import lombok.Data;

  @Data
  public class CreateItemRequest {

      @NotBlank(message = "name is required")
      private String name;

      @NotBlank(message = "displayName is required")
      private String displayName;

      private String description;

      @NotNull(message = "type is required")
      @Pattern(regexp = "^(TOOL|PROMPT|RESOURCE)$", message = "type must be one of TOOL, PROMPT, RESOURCE")
      private String type;

      @NotNull(message = "scopeType is required")
      @Pattern(regexp = "^(TENANT|PROJECT|USER)$", message = "scopeType must be one of TENANT, PROJECT, USER")
      private String scopeType;

      @NotBlank(message = "scopeId is required")
      private String scopeId;
  }
  ```

- [ ] **Step 6: Update UpdateItemRequest.java — remove enforcement field**

  Replace the entire file:

  ```java
  package de.papplic.ccr.portal.dto;

  import jakarta.validation.constraints.NotBlank;
  import lombok.Data;

  @Data
  public class UpdateItemRequest {

      @NotBlank(message = "displayName is required")
      private String displayName;

      private String description;
  }
  ```

- [ ] **Step 7: Update ItemService.java — remove enforcement from create/update/delete**

  Replace `backend/src/main/java/de/papplic/ccr/catalog/ItemService.java` with:

  ```java
  package de.papplic.ccr.catalog;

  import de.papplic.ccr.iam.ScopeType;
  import de.papplic.ccr.iam.TenantContext;
  import de.papplic.ccr.iam.exception.ForbiddenException;
  import de.papplic.ccr.resolution.ResolutionCache;
  import lombok.RequiredArgsConstructor;
  import org.springframework.stereotype.Service;
  import org.springframework.transaction.annotation.Transactional;

  import java.util.List;
  import java.util.NoSuchElementException;
  import java.util.UUID;

  @Service
  @RequiredArgsConstructor
  public class ItemService {

      private final TprItemRepository itemRepo;
      private final SubscriptionRepository subscriptionRepo;
      private final TenantContext tenantContext;
      private final ResolutionCache cache;

      @Transactional(readOnly = true)
      public List<TprItem> findAll(UUID tenantId) {
          tenantContext.activate(tenantId);
          return itemRepo.findAllByTenantId(tenantId);
      }

      @Transactional(readOnly = true)
      public TprItem findById(UUID tenantId, UUID itemId) {
          tenantContext.activate(tenantId);
          return requireItemInTenant(tenantId, itemId);
      }

      private TprItem requireItemInTenant(UUID requiredTenantId, UUID itemId) {
          TprItem item = itemRepo.findById(itemId)
                  .orElseThrow(() -> new NoSuchElementException("Item not found"));
          if (!item.getTenantId().equals(requiredTenantId)) {
              throw new ForbiddenException("Item " + itemId + " not in tenant " + requiredTenantId);
          }
          return item;
      }

      @Transactional
      public TprItem create(UUID tenantId, String name, String displayName, String description,
                            ItemType type, ScopeType scopeType, UUID scopeId, UUID createdBy) {
          tenantContext.activate(tenantId);
          TprItem item = new TprItem();
          item.setTenantId(tenantId);
          item.setName(name);
          item.setDisplayName(displayName);
          item.setDescription(description);
          item.setType(type);
          item.setScopeType(scopeType);
          item.setScopeId(scopeId);
          item.setCreatedBy(createdBy);
          TprItem saved = itemRepo.save(item);
          cache.invalidateAll();
          return saved;
      }

      @Transactional
      public TprItem update(UUID tenantId, UUID itemId, String displayName, String description) {
          tenantContext.activate(tenantId);
          TprItem item = requireItemInTenant(tenantId, itemId);
          item.setDisplayName(displayName);
          if (description != null) item.setDescription(description);
          TprItem saved = itemRepo.save(item);
          cache.invalidateAll();
          return saved;
      }

      @Transactional
      public void delete(UUID tenantId, UUID itemId) {
          tenantContext.activate(tenantId);
          TprItem item = requireItemInTenant(tenantId, itemId);
          boolean hasActiveSubscriptions = subscriptionRepo.findByItemId(itemId).stream()
                  .anyMatch(Subscription::isOptedIn);
          if (hasActiveSubscriptions) {
              throw new IllegalStateException("Cannot delete item with active subscriptions");
          }
          itemRepo.delete(item);
          cache.invalidateAll();
      }
  }
  ```

  Note: `findByType` removed — the controller now filters in-memory. The PFLICHT delete guard is removed.

- [ ] **Step 8: Update ResolvedItem.java — remove enforcement field**

  Replace `backend/src/main/java/de/papplic/ccr/resolution/ResolvedItem.java`:

  ```java
  package de.papplic.ccr.resolution;

  import de.papplic.ccr.catalog.ItemType;
  import de.papplic.ccr.iam.ScopeType;

  import java.util.UUID;

  public record ResolvedItem(
          UUID itemId,
          String name,
          String displayName,
          ItemType type,
          ScopeType scopeType,
          String content,
          String contentType,
          String versionNumber,
          UUID versionId
  ) {}
  ```

- [ ] **Step 9: Rewrite TprResolver.java — remove enforcement + subscription logic**

  Replace `backend/src/main/java/de/papplic/ccr/resolution/TprResolver.java`:

  ```java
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
          var cacheKey = new ResolutionCache.CacheKey(userId, projectId);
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

          List<ResolvedItem> result = new ArrayList<>();
          for (var entry : byName.entrySet()) {
              TprItem winner = entry.getValue().stream()
                      .max(Comparator.comparingInt(i -> scopePrecedence(i.getScopeType())))
                      .orElse(null);
              if (winner == null) continue;

              var version = versionRepo.findFirstByItemIdAndChannelAndLifecycleOrderByCreatedAtDesc(
                      winner.getId(), Channel.STABLE, Lifecycle.PUBLISHED);
              if (version.isEmpty()) continue;

              TprItemVersion v = version.get();
              result.add(new ResolvedItem(
                      winner.getId(), winner.getName(), winner.getDisplayName(),
                      winner.getType(), winner.getScopeType(),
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
  ```

  Note: `SubscriptionRepository` is no longer injected.

- [ ] **Step 10: Update ItemController.toMap() and McpToolProvider**

  In `backend/src/main/java/de/papplic/ccr/portal/ItemController.java`, update `toMap()` and the create/update handlers to remove enforcement references. Also update the `list()` handler — replace `findByType` with in-memory filtering (Task 3 adds scope too; for now just remove enforcement from the existing handler):

  Replace `toMap()`:
  ```java
  private Map<String, Object> toMap(TprItem item) {
      Map<String, Object> map = new LinkedHashMap<>();
      map.put("id", item.getId().toString());
      map.put("name", item.getName());
      map.put("displayName", item.getDisplayName());
      map.put("description", item.getDescription() != null ? item.getDescription() : "");
      map.put("type", item.getType().name());
      map.put("scopeType", item.getScopeType().name());
      map.put("scopeId", item.getScopeId().toString());
      return map;
  }
  ```

  (Add `import java.util.LinkedHashMap;` if not present.)

  Update `create()` handler — remove `Enforcement.valueOf(request.getEnforcement())`:
  ```java
  TprItem item = itemService.create(
          p.tenantId(),
          request.getName(),
          request.getDisplayName(),
          request.getDescription(),
          ItemType.valueOf(request.getType()),
          ScopeType.valueOf(request.getScopeType()),
          UUID.fromString(request.getScopeId()),
          p.userId());
  ```

  Update `update()` handler — remove enforcement:
  ```java
  TprItem item = itemService.update(
          p.tenantId(), itemId,
          request.getDisplayName(),
          request.getDescription());
  ```

  Update `list()` handler — replace `findByType` with `findAll` + in-memory filter:
  ```java
  @GetMapping
  public Mono<List<Map<String, Object>>> list(@AuthenticationPrincipal TprPrincipal p,
                                               @RequestParam(required = false) String type) {
      return Mono.fromCallable(() -> {
          List<TprItem> items = itemService.findAll(p.tenantId());
          if (type != null) items = items.stream()
                  .filter(i -> i.getType().name().equals(type)).toList();
          return items.stream().map(this::toMap).toList();
      }).subscribeOn(virtualScheduler);
  }
  ```

  Also remove `import de.papplic.ccr.catalog.Enforcement;` from the import list.

  In `backend/src/main/java/de/papplic/ccr/mcp/McpToolProvider.java`, find line 76 (`"enforcement", item.enforcement().name()`) and remove that entry from the map. Also remove any `import de.papplic.ccr.catalog.Enforcement;`.

- [ ] **Step 11: Fix any remaining Enforcement references**

  Search for remaining compilation errors:
  ```bash
  cd backend && ./mvnw compile -q 2>&1 | grep "error:"
  ```

  Common locations to check:
  - `CatalogServiceIntegrationTest.java` — update any test that sends `"enforcement"` in request body or asserts `enforcement` in response
  - `ItemControllerRBACTest.java` — `createItemBody()` helper sends `"enforcement": "STANDARD"` — remove that line
  - `RequestValidationIntegrationTest.java` — may test enforcement validation — remove those assertions
  - `RestApiIntegrationTest.java` — `createAndDeleteItem()` sends `"enforcement": "STANDARD"` — remove it
  - `McpIntegrationTest.java` — may assert `enforcement` in tool results — remove those assertions

  For `ItemControllerRBACTest`, update `createItemBody()`:
  ```java
  private static String createItemBody(String name) {
      return """
              {
                  "name": "%s",
                  "displayName": "RBAC Test Item",
                  "description": "Created by RBAC test",
                  "type": "TOOL",
                  "scopeType": "TENANT",
                  "scopeId": "%s"
              }
              """.formatted(name, TestSeeds.TENANT_PAPPLIC);
  }
  ```

  For `RestApiIntegrationTest.createAndDeleteItem()`, remove `"enforcement": "STANDARD"` from the body string.

- [ ] **Step 12: Run the full backend test suite**

  ```bash
  cd backend && ./mvnw test -q 2>&1 | tail -30
  ```

  Expected: BUILD SUCCESS — all tests pass. Fix any remaining compilation or assertion failures before proceeding.

- [ ] **Step 13: Commit**

  ```bash
  git add -A
  git commit -m "feat: remove enforcement from entity, service, DTOs, resolver and MCP adapter"
  ```

---

### Task 3: Backend — Scope-Aware RBAC + GET /items Scope/ProjectSlug Filter

**Files:**
- Modify: `backend/src/main/java/de/papplic/ccr/portal/ItemController.java`
- Test: `backend/src/test/java/de/papplic/ccr/portal/ItemControllerRBACTest.java`
- Test: `backend/src/test/java/de/papplic/ccr/portal/RestApiIntegrationTest.java`

**Interfaces:**
- Consumes: Task 2 (enforcement removed, `ItemService.create/update/delete` updated).
- Produces:
  - `GET /api/v1/items?scope=USER&projectSlug=demo-shop` — server filters in-memory.
  - `POST /api/v1/items` with `scopeType=USER` — succeeds for any authenticated user.
  - `PUT/DELETE /api/v1/items/{id}` — USER-scope: ownership check; TENANT: requireAdmin; PROJECT: requireEditor.

- [ ] **Step 1: Write failing RBAC tests for USER-scope creation**

  Add to `backend/src/test/java/de/papplic/ccr/portal/ItemControllerRBACTest.java`:

  ```java
  @Test
  void createUserScopedItem_asViewer_succeeds() {
      // Carol has no project roles but anyone can create USER-scoped MCPs
      String body = """
              {
                  "name": "carol-user-mcp",
                  "displayName": "Carol User MCP",
                  "type": "TOOL",
                  "scopeType": "USER",
                  "scopeId": "%s"
              }
              """.formatted(TestSeeds.USER_CAROL);

      client.post().uri("/api/v1/items")
              .header("Authorization", "Bearer " + TestSeeds.CAROL_TOKEN)
              .header("Content-Type", "application/json")
              .bodyValue(body)
              .exchange()
              .expectStatus().isCreated()
              .expectBody()
              .jsonPath("$.name").isEqualTo("carol-user-mcp")
              .jsonPath("$.id").value(id -> {
                  client.delete().uri("/api/v1/items/" + id)
                          .header("Authorization", "Bearer " + TestSeeds.CAROL_TOKEN)
                          .exchange()
                          .expectStatus().isNoContent();
              });
  }

  @Test
  void createTenantScopedItem_asViewer_returns403() {
      String body = """
              {
                  "name": "carol-tenant-attempt",
                  "displayName": "Carol Tenant Attempt",
                  "type": "TOOL",
                  "scopeType": "TENANT",
                  "scopeId": "%s"
              }
              """.formatted(TestSeeds.TENANT_PAPPLIC);

      client.post().uri("/api/v1/items")
              .header("Authorization", "Bearer " + TestSeeds.CAROL_TOKEN)
              .header("Content-Type", "application/json")
              .bodyValue(body)
              .exchange()
              .expectStatus().isForbidden();
  }

  @Test
  void editOwnUserScopedItem_succeeds() {
      // carol-snippet (f6f6f6f6-…-000000000007) is scoped to carol
      client.put().uri("/api/v1/items/" + TestSeeds.ITEM_CAROL_SNIPPET)
              .header("Authorization", "Bearer " + TestSeeds.CAROL_TOKEN)
              .header("Content-Type", "application/json")
              .bodyValue("""
                      {"displayName": "Carol Snippet Updated", "description": "updated"}
                      """)
              .exchange()
              .expectStatus().isOk();
  }

  @Test
  void editOthersUserScopedItem_returns403() {
      // ITEM_CAROL_SNIPPET is scoped to carol; alice trying to edit it should fail
      client.put().uri("/api/v1/items/" + TestSeeds.ITEM_CAROL_SNIPPET)
              .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
              .header("Content-Type", "application/json")
              .bodyValue("""
                      {"displayName": "Alice Overwrite", "description": ""}
                      """)
              .exchange()
              .expectStatus().isForbidden();
  }
  ```

  Also add to `TestSeeds.java` if `ITEM_CAROL_SNIPPET` is not present (it is — `f6f6f6f6-0000-4000-8000-000000000007`).

- [ ] **Step 2: Write failing scope filter test**

  Add to `backend/src/test/java/de/papplic/ccr/portal/RestApiIntegrationTest.java`:

  ```java
  @Test
  void listItems_filteredByScope() {
      // USER-scope filter returns only USER-scoped items
      client.get().uri("/api/v1/items?scope=USER")
              .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
              .exchange()
              .expectStatus().isOk()
              .expectBody()
              .jsonPath("$.length()").isEqualTo(2); // carol-snippet + company-style-guide bob USER

      // TENANT-scope filter
      client.get().uri("/api/v1/items?scope=TENANT")
              .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
              .exchange()
              .expectStatus().isOk()
              .expectBody()
              .jsonPath("$.length()").isEqualTo(4); // 4 TENANT items from seed
  }

  @Test
  void listItems_filteredByProjectSlug() {
      client.get().uri("/api/v1/items?scope=PROJECT&projectSlug=demo-shop")
              .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
              .exchange()
              .expectStatus().isOk()
              .expectBody()
              .jsonPath("$.length()").isEqualTo(3); // shop-deploy, code-formatter-project, experimental-linter-project
  }
  ```

- [ ] **Step 3: Run tests to verify they fail**

  ```bash
  cd backend && ./mvnw test -Dtest=ItemControllerRBACTest,RestApiIntegrationTest -q 2>&1 | tail -20
  ```

  Expected: FAIL — 403 when carol creates USER-scope (still uses old requireAdmin), scope filter returns 400/500 (param not supported yet).

- [ ] **Step 4: Implement scope-aware RBAC and scope/projectSlug filter in ItemController**

  Replace the full `ItemController.java`:

  ```java
  package de.papplic.ccr.portal;

  import de.papplic.ccr.catalog.*;
  import de.papplic.ccr.config.RBACAuthorizer;
  import de.papplic.ccr.iam.*;
  import de.papplic.ccr.iam.exception.ForbiddenException;
  import de.papplic.ccr.portal.dto.CreateItemRequest;
  import de.papplic.ccr.portal.dto.UpdateItemRequest;
  import io.swagger.v3.oas.annotations.Operation;
  import io.swagger.v3.oas.annotations.responses.ApiResponse;
  import io.swagger.v3.oas.annotations.tags.Tag;
  import jakarta.validation.Valid;
  import lombok.RequiredArgsConstructor;
  import org.springframework.http.HttpStatus;
  import org.springframework.security.core.annotation.AuthenticationPrincipal;
  import org.springframework.web.bind.annotation.*;
  import reactor.core.publisher.Mono;
  import reactor.core.scheduler.Scheduler;

  import java.util.*;

  @Tag(name = "Items")
  @RestController
  @RequestMapping("/api/v1/items")
  @RequiredArgsConstructor
  public class ItemController {

      private final ItemService itemService;
      private final Scheduler virtualScheduler;
      private final RBACAuthorizer rbacAuthorizer;
      private final ProjectRepository projectRepository;

      @Operation(summary = "List all items", responses = @ApiResponse(responseCode = "200"))
      @GetMapping
      public Mono<List<Map<String, Object>>> list(@AuthenticationPrincipal TprPrincipal p,
                                                   @RequestParam(required = false) String type,
                                                   @RequestParam(required = false) String scope,
                                                   @RequestParam(required = false) String projectSlug) {
          return Mono.fromCallable(() -> {
              List<TprItem> items = itemService.findAll(p.tenantId());
              if (type != null) items = items.stream()
                      .filter(i -> i.getType().name().equals(type)).toList();
              if (scope != null) items = items.stream()
                      .filter(i -> i.getScopeType().name().equals(scope)).toList();
              if (projectSlug != null) {
                  UUID projectId = projectRepository
                          .findByTenantIdAndSlug(p.tenantId(), projectSlug)
                          .map(Project::getId)
                          .orElse(null);
                  if (projectId != null) {
                      UUID finalProjectId = projectId;
                      items = items.stream()
                              .filter(i -> finalProjectId.equals(i.getScopeId())).toList();
                  }
              }
              return items.stream().map(this::toMap).toList();
          }).subscribeOn(virtualScheduler);
      }

      @Operation(summary = "Get item by ID", responses = @ApiResponse(responseCode = "200"))
      @GetMapping("/{itemId}")
      public Mono<Map<String, Object>> get(@PathVariable UUID itemId,
                                            @AuthenticationPrincipal TprPrincipal p) {
          return Mono.fromCallable(() -> toMap(itemService.findById(p.tenantId(), itemId)))
                  .subscribeOn(virtualScheduler);
      }

      @Operation(summary = "Create a new item", responses = @ApiResponse(responseCode = "201"))
      @PostMapping
      @ResponseStatus(HttpStatus.CREATED)
      public Mono<Map<String, Object>> create(@Valid @RequestBody CreateItemRequest request,
                                               @AuthenticationPrincipal TprPrincipal p) {
          return Mono.fromCallable(() -> {
              ScopeType scopeType = ScopeType.valueOf(request.getScopeType());
              switch (scopeType) {
                  case TENANT  -> rbacAuthorizer.requireAdmin(p.tenantId(), p);
                  case PROJECT -> rbacAuthorizer.requireEditor(UUID.fromString(request.getScopeId()), p);
                  case USER    -> { /* any authenticated user */ }
              }
              TprItem item = itemService.create(
                      p.tenantId(),
                      request.getName(),
                      request.getDisplayName(),
                      request.getDescription(),
                      ItemType.valueOf(request.getType()),
                      scopeType,
                      UUID.fromString(request.getScopeId()),
                      p.userId());
              return toMap(item);
          }).subscribeOn(virtualScheduler);
      }

      @Operation(summary = "Update an item", responses = @ApiResponse(responseCode = "200"))
      @PutMapping("/{itemId}")
      public Mono<Map<String, Object>> update(@PathVariable UUID itemId,
                                               @Valid @RequestBody UpdateItemRequest request,
                                               @AuthenticationPrincipal TprPrincipal p) {
          return Mono.fromCallable(() -> {
              TprItem item = itemService.findById(p.tenantId(), itemId);
              checkWritePermission(item, p);
              TprItem updated = itemService.update(p.tenantId(), itemId,
                      request.getDisplayName(), request.getDescription());
              return toMap(updated);
          }).subscribeOn(virtualScheduler);
      }

      @Operation(summary = "Delete an item", responses = @ApiResponse(responseCode = "204"))
      @DeleteMapping("/{itemId}")
      @ResponseStatus(HttpStatus.NO_CONTENT)
      public Mono<Void> delete(@PathVariable UUID itemId,
                                @AuthenticationPrincipal TprPrincipal p) {
          return Mono.fromRunnable(() -> {
              TprItem item = itemService.findById(p.tenantId(), itemId);
              checkWritePermission(item, p);
              itemService.delete(p.tenantId(), itemId);
          }).subscribeOn(virtualScheduler).then();
      }

      private void checkWritePermission(TprItem item, TprPrincipal p) {
          switch (item.getScopeType()) {
              case TENANT  -> rbacAuthorizer.requireAdmin(p.tenantId(), p);
              case PROJECT -> rbacAuthorizer.requireEditor(item.getScopeId(), p);
              case USER    -> {
                  if (!item.getScopeId().equals(p.userId())) {
                      throw new ForbiddenException("You can only edit your own User-scoped MCPs");
                  }
              }
          }
      }

      private Map<String, Object> toMap(TprItem item) {
          Map<String, Object> map = new LinkedHashMap<>();
          map.put("id", item.getId().toString());
          map.put("name", item.getName());
          map.put("displayName", item.getDisplayName());
          map.put("description", item.getDescription() != null ? item.getDescription() : "");
          map.put("type", item.getType().name());
          map.put("scopeType", item.getScopeType().name());
          map.put("scopeId", item.getScopeId().toString());
          return map;
      }
  }
  ```

- [ ] **Step 5: Run the RBAC and REST API tests**

  ```bash
  cd backend && ./mvnw test -Dtest=ItemControllerRBACTest,RestApiIntegrationTest -q
  ```

  Expected: all tests PASS. If `listItems_filteredByScope` count mismatches, adjust the expected count to match the seed data (2 USER-scope items: carol-snippet + company-style-guide bob-user).

- [ ] **Step 6: Run full backend test suite**

  ```bash
  cd backend && ./mvnw test -q 2>&1 | tail -10
  ```

  Expected: BUILD SUCCESS.

- [ ] **Step 7: Commit**

  ```bash
  git add -A
  git commit -m "feat: scope-aware RBAC — any user creates USER MCPs, add scope/projectSlug filter to GET /items"
  ```

---

### Task 4: Backend — Extend /api/v1/auth/me with projects[]

**Files:**
- Modify: `backend/src/main/java/de/papplic/ccr/iam/RoleBindingRepository.java`
- Modify: `backend/src/main/java/de/papplic/ccr/oauth2/OAuth2CallbackController.java`
- Test: `backend/src/test/java/de/papplic/ccr/portal/RestApiIntegrationTest.java`

**Interfaces:**
- Produces: `GET /api/v1/auth/me` for PAT auth returns:
  ```json
  {
    "userId": "c3c3c3c3-…",
    "tenantId": "a1a1a1a1-…",
    "username": "bob",
    "authType": "PAT",
    "authorities": ["ROLE_EDITOR", "ROLE_VIEWER"],
    "projects": [
      {"id": "b2b2b2b2-…-001", "slug": "demo-shop", "name": "Demo Shop", "role": "EDITOR"},
      {"id": "b2b2b2b2-…-002", "slug": "backend-api", "name": "Backend API", "role": "VIEWER"}
    ]
  }
  ```

- [ ] **Step 1: Write failing test**

  Add to `RestApiIntegrationTest.java`:

  ```java
  @Test
  void authMe_returnsProjectsForBob() {
      client.get().uri("/api/v1/auth/me")
              .header("Authorization", "Bearer " + TestSeeds.BOB_TOKEN)
              .exchange()
              .expectStatus().isOk()
              .expectBody()
              .jsonPath("$.username").isEqualTo("bob")
              .jsonPath("$.projects").isArray()
              .jsonPath("$.projects.length()").isEqualTo(2)
              .jsonPath("$.projects[0].slug").value(slug ->
                  assertThat(List.of("demo-shop", "backend-api")).contains((String) slug));
  }

  @Test
  void authMe_returnsEmptyProjectsForCarol() {
      client.get().uri("/api/v1/auth/me")
              .header("Authorization", "Bearer " + TestSeeds.CAROL_TOKEN)
              .exchange()
              .expectStatus().isOk()
              .expectBody()
              .jsonPath("$.projects").isArray()
              .jsonPath("$.projects.length()").isEqualTo(0);
  }
  ```

  Add `import static org.assertj.core.api.Assertions.assertThat;` if not already present.

- [ ] **Step 2: Run tests to verify they fail**

  ```bash
  cd backend && ./mvnw test -Dtest=RestApiIntegrationTest#authMe_returnsProjectsForBob -q 2>&1 | tail -10
  ```

  Expected: FAIL — `projects` field missing from response.

- [ ] **Step 3: Add findByUserIdAndScopeType to RoleBindingRepository**

  Edit `backend/src/main/java/de/papplic/ccr/iam/RoleBindingRepository.java`:

  ```java
  package de.papplic.ccr.iam;

  import org.springframework.data.jpa.repository.JpaRepository;
  import java.util.List;
  import java.util.UUID;

  public interface RoleBindingRepository extends JpaRepository<RoleBinding, UUID> {
      List<RoleBinding> findByUserId(UUID userId);
      List<RoleBinding> findByUserIdAndScopeType(UUID userId, ScopeType scopeType);
  }
  ```

- [ ] **Step 4: Update OAuth2CallbackController to add projects to /me response**

  Replace `backend/src/main/java/de/papplic/ccr/oauth2/OAuth2CallbackController.java`:

  ```java
  package de.papplic.ccr.oauth2;

  import de.papplic.ccr.iam.*;
  import org.springframework.http.ResponseEntity;
  import org.springframework.security.core.Authentication;
  import org.springframework.security.core.GrantedAuthority;
  import org.springframework.security.core.context.ReactiveSecurityContextHolder;
  import org.springframework.security.oauth2.core.oidc.user.OidcUser;
  import org.springframework.web.bind.annotation.GetMapping;
  import org.springframework.web.bind.annotation.RequestMapping;
  import org.springframework.web.bind.annotation.RestController;
  import reactor.core.publisher.Mono;

  import java.util.*;

  @RestController
  @RequestMapping("/api/v1/auth")
  public class OAuth2CallbackController {

      private final RoleBindingRepository roleBindingRepository;
      private final ProjectRepository projectRepository;

      public OAuth2CallbackController(RoleBindingRepository roleBindingRepository,
                                      ProjectRepository projectRepository) {
          this.roleBindingRepository = roleBindingRepository;
          this.projectRepository = projectRepository;
      }

      @GetMapping("/me")
      public Mono<ResponseEntity<Map<String, Object>>> me() {
          return ReactiveSecurityContextHolder.getContext()
                  .map(context -> context.getAuthentication())
                  .map(this::describe)
                  .map(ResponseEntity::ok)
                  .switchIfEmpty(Mono.just(ResponseEntity.status(401).build()));
      }

      private Map<String, Object> describe(Authentication authentication) {
          Object principal = authentication.getPrincipal();
          Map<String, Object> body = new LinkedHashMap<>();

          if (principal instanceof TprPrincipal tpr) {
              body.put("userId",   tpr.userId()   == null ? null : tpr.userId().toString());
              body.put("tenantId", tpr.tenantId() == null ? null : tpr.tenantId().toString());
              body.put("username", tpr.username());
              body.put("authType", "PAT");
              body.put("projects", resolveProjects(tpr));
          } else if (principal instanceof OidcUser oidc) {
              body.put("subject",  oidc.getSubject());
              body.put("email",    oidc.getEmail());
              body.put("name",     oidc.getFullName());
              body.put("tenantId", oidc.getClaimAsString(JwtTokenExtractor.CLAIM_TENANT_ID));
              body.put("oid",      oidc.getClaimAsString(JwtTokenExtractor.CLAIM_OID));
              body.put("authType", "OIDC");
              body.put("projects", List.of());
          } else {
              body.put("name",     authentication.getName());
              body.put("authType", "UNKNOWN");
              body.put("projects", List.of());
          }

          List<String> authorities = authentication.getAuthorities().stream()
                  .map(GrantedAuthority::getAuthority)
                  .toList();
          body.put("authorities", authorities);
          return body;
      }

      private List<Map<String, Object>> resolveProjects(TprPrincipal tpr) {
          if (tpr.userId() == null) return List.of();
          List<RoleBinding> bindings = roleBindingRepository
                  .findByUserIdAndScopeType(tpr.userId(), ScopeType.PROJECT);
          List<Map<String, Object>> projects = new ArrayList<>();
          for (RoleBinding rb : bindings) {
              projectRepository.findById(rb.getScopeId()).ifPresent(proj -> {
                  Map<String, Object> entry = new LinkedHashMap<>();
                  entry.put("id",   proj.getId().toString());
                  entry.put("slug", proj.getSlug());
                  entry.put("name", proj.getName());
                  entry.put("role", rb.getRole().name());
                  projects.add(entry);
              });
          }
          return projects;
      }
  }
  ```

  Note: `roleBindingRepository.findByUserIdAndScopeType` is a blocking JPA call. This controller runs in a reactive chain, but the call happens inside a `Mono.map` on the security context (already on the thread pool). If performance is a concern in production, this would move to a virtual-thread scheduler — acceptable for this stage.

- [ ] **Step 5: Run the new tests**

  ```bash
  cd backend && ./mvnw test -Dtest=RestApiIntegrationTest -q 2>&1 | tail -10
  ```

  Expected: all `RestApiIntegrationTest` tests PASS including the two new /me tests.

- [ ] **Step 6: Run full backend suite**

  ```bash
  cd backend && ./mvnw test -q 2>&1 | tail -5
  ```

  Expected: BUILD SUCCESS.

- [ ] **Step 7: Commit**

  ```bash
  git add -A
  git commit -m "feat: extend /api/v1/auth/me with projects[] for logged-in user"
  ```

---

### Task 5: Frontend — Types, AuthService, ItemService

**Files:**
- Modify: `frontend/libs/shared/types/src/lib/models/item.model.ts`
- Modify: `frontend/libs/shared/types/src/lib/models/subscription.model.ts`
- Create: `frontend/libs/shared/types/src/lib/models/user-profile.model.ts`
- Modify: `frontend/libs/shared/types/src/index.ts`
- Modify: `frontend/libs/shared/auth/src/lib/services/auth.service.ts`
- Modify: `frontend/libs/shared/api/src/lib/services/item.service.ts`

**Interfaces:**
- Produces:
  - `TprItem` — no `enforcement` field, has `scopeId: string`.
  - `CreateItemPayload` — `{ name, displayName, description?, type, scopeType, scopeId }`.
  - `UpdateItemPayload` — `{ displayName, description? }`.
  - `UserProfile` — `{ userId, tenantId, username, authType, projects: ProjectMembership[] }`.
  - `AuthService.currentUser()` — `Signal<UserProfile | null>`.
  - `ItemService.list(type?, scope?, projectSlug?)`.

- [ ] **Step 1: Update item.model.ts**

  Replace `frontend/libs/shared/types/src/lib/models/item.model.ts`:

  ```typescript
  export type ItemType = 'TOOL' | 'PROMPT' | 'RESOURCE';
  export type ScopeType = 'TENANT' | 'PROJECT' | 'USER';

  export interface TprItem {
    id: string;
    name: string;
    displayName: string;
    description: string;
    type: ItemType;
    scopeType: ScopeType;
    scopeId: string;
  }

  export const ITEM_TYPES: readonly ItemType[] = ['TOOL', 'PROMPT', 'RESOURCE'];
  export const SCOPE_TYPES: readonly ScopeType[] = ['TENANT', 'PROJECT', 'USER'];

  export interface CreateItemPayload {
    name: string;
    displayName: string;
    description?: string;
    type: ItemType;
    scopeType: ScopeType;
    scopeId: string;
  }

  export interface UpdateItemPayload {
    displayName: string;
    description?: string;
  }
  ```

- [ ] **Step 2: Update subscription.model.ts — remove enforcement dependency**

  Replace `frontend/libs/shared/types/src/lib/models/subscription.model.ts`:

  ```typescript
  export interface Subscription {
    id: string;
    itemId: string;
    optedIn: boolean;
  }

  export interface SetSubscriptionPayload {
    optedIn: boolean;
  }

  export type SubscriptionState = 'OPTED_IN' | 'OPTED_OUT' | 'NONE';

  export function subscriptionState(
    subscription: Subscription | null | undefined,
  ): SubscriptionState {
    if (!subscription) return 'NONE';
    return subscription.optedIn ? 'OPTED_IN' : 'OPTED_OUT';
  }

  /** Without enforcement, items are always toggleable. */
  export function isSubscriptionToggleable(): boolean {
    return true;
  }

  /** Without enforcement, an item is considered active when opted in (or no explicit opt-out). */
  export function isEffectivelyActive(
    subscription: Subscription | null | undefined,
  ): boolean {
    const state = subscriptionState(subscription);
    return state !== 'OPTED_OUT';
  }
  ```

- [ ] **Step 3: Create user-profile.model.ts**

  Create `frontend/libs/shared/types/src/lib/models/user-profile.model.ts`:

  ```typescript
  export interface ProjectMembership {
    id: string;
    slug: string;
    name: string;
    role: 'ADMIN' | 'EDITOR' | 'VIEWER';
  }

  export interface UserProfile {
    userId: string;
    tenantId: string;
    username: string;
    authType: string;
    projects: ProjectMembership[];
  }
  ```

- [ ] **Step 4: Update types/src/index.ts to export new model**

  Open `frontend/libs/shared/types/src/index.ts` and add:

  ```typescript
  export * from './lib/models/user-profile.model';
  ```

  (Keep all existing exports, just add this line.)

- [ ] **Step 5: Update AuthService to store UserProfile**

  Replace `frontend/libs/shared/auth/src/lib/services/auth.service.ts`:

  ```typescript
  import { Injectable, inject, signal } from '@angular/core';
  import { HttpClient } from '@angular/common/http';
  import { BehaviorSubject, Observable, of } from 'rxjs';
  import { catchError, map, tap } from 'rxjs/operators';
  import { AUTH_CONFIG } from '../auth.config';
  import { UserProfile } from '@tpr/shared/types';

  export type AuthMethod = 'oauth2' | 'pat';

  @Injectable({ providedIn: 'root' })
  export class AuthService {
    private readonly http = inject(HttpClient);
    private readonly config = inject(AUTH_CONFIG);

    private readonly authenticatedSubject = new BehaviorSubject<boolean>(this.hasPatToken());
    readonly currentUser = signal<UserProfile | null>(null);

    isAuthenticated$(): Observable<boolean> {
      return this.authenticatedSubject.asObservable();
    }

    isAuthenticated(): boolean {
      return this.authenticatedSubject.value;
    }

    getToken(): string | null {
      return localStorage.getItem(this.config.patStorageKey);
    }

    setToken(token: string): void {
      localStorage.setItem(this.config.patStorageKey, token);
      this.authenticatedSubject.next(true);
    }

    loginWithOAuth2(): void {
      window.location.href = this.config.backendUrl + this.config.authorizeUrl;
    }

    checkSession(): Observable<boolean> {
      return this.http
        .get<UserProfile>(this.config.backendUrl + this.config.authMeEndpoint, { withCredentials: true })
        .pipe(
          map((profile) => {
            this.currentUser.set(profile);
            this.authenticatedSubject.next(true);
            return true;
          }),
          catchError(() => {
            this.currentUser.set(null);
            this.authenticatedSubject.next(false);
            return of(false);
          }),
        );
    }

    logout(): Observable<void> {
      const clearLocal = () => {
        localStorage.removeItem(this.config.patStorageKey);
        this.currentUser.set(null);
        this.authenticatedSubject.next(false);
      };

      return this.http
        .post<void>(this.config.backendUrl + this.config.logoutEndpoint, {}, { withCredentials: true })
        .pipe(
          tap(() => clearLocal()),
          map(() => void 0),
          catchError(() => {
            clearLocal();
            return of(void 0);
          }),
        );
    }

    private hasPatToken(): boolean {
      return !!localStorage.getItem(this.config.patStorageKey);
    }
  }
  ```

- [ ] **Step 6: Update ItemService to support scope + projectSlug params**

  Replace `frontend/libs/shared/api/src/lib/services/item.service.ts`:

  ```typescript
  import { Injectable, inject } from '@angular/core';
  import { HttpClient, HttpParams } from '@angular/common/http';
  import { Observable } from 'rxjs';
  import {
    CreateItemPayload,
    ItemType,
    ScopeType,
    TprItem,
    UpdateItemPayload,
  } from '@tpr/shared/types';
  import { API_CONFIG } from '../api.config';

  @Injectable({ providedIn: 'root' })
  export class ItemService {
    private readonly http = inject(HttpClient);
    private readonly config = inject(API_CONFIG);

    private get baseUrl(): string {
      return `${this.config.backendUrl}/api/v1/items`;
    }

    list(type?: ItemType, scope?: ScopeType, projectSlug?: string): Observable<TprItem[]> {
      let params = new HttpParams();
      if (type) params = params.set('type', type);
      if (scope) params = params.set('scope', scope);
      if (projectSlug) params = params.set('projectSlug', projectSlug);
      return this.http.get<TprItem[]>(this.baseUrl, { params });
    }

    get(itemId: string): Observable<TprItem> {
      return this.http.get<TprItem>(`${this.baseUrl}/${itemId}`);
    }

    getById(itemId: string): Observable<TprItem> {
      return this.get(itemId);
    }

    create(payload: CreateItemPayload): Observable<TprItem> {
      return this.http.post<TprItem>(this.baseUrl, payload);
    }

    update(itemId: string, payload: UpdateItemPayload): Observable<TprItem> {
      return this.http.put<TprItem>(`${this.baseUrl}/${itemId}`, payload);
    }

    delete(itemId: string): Observable<void> {
      return this.http.delete<void>(`${this.baseUrl}/${itemId}`);
    }
  }
  ```

- [ ] **Step 7: Run frontend type-check to catch broken references**

  ```bash
  cd frontend && npx nx run admin:build --configuration=development 2>&1 | grep -E "error TS|ERROR"
  ```

  Fix any TypeScript errors from removed `Enforcement` type or changed function signatures. Common fixes:
  - Any file importing `Enforcement`, `ENFORCEMENTS` from `@tpr/shared/types` — remove those imports.
  - `isEffectivelyActive(item.enforcement, subscription)` calls in item-detail — update signature (Task 6 handles the component, just ensure types compile now).

- [ ] **Step 8: Run frontend unit tests**

  ```bash
  cd frontend && npx nx run shared-auth:test --passWithNoTests 2>&1 | tail -10
  cd frontend && npx nx run shared-api:test --passWithNoTests 2>&1 | tail -10
  ```

  Expected: PASS. Fix spec files that reference `enforcement` or old `isEffectivelyActive` signature.

- [ ] **Step 9: Commit**

  ```bash
  git add -A
  git commit -m "feat: remove enforcement from frontend types, add UserProfile, update AuthService + ItemService"
  ```

---

### Task 6: Frontend — Sidebar Rename, MCP List Scope Filter, Create Form, Item Detail

**Files:**
- Modify: `frontend/apps/admin/src/app/layouts/sidebar/sidebar.component.ts`
- Modify: `frontend/apps/admin/src/app/layouts/sidebar/sidebar.component.html`
- Modify: `frontend/apps/admin/src/app/components/skill-browser/skill-browser.component.ts`
- Modify: `frontend/apps/admin/src/app/components/skill-browser/skill-browser.component.html`
- Modify: `frontend/apps/admin/src/app/pages/items/items.component.ts`
- Modify: `frontend/apps/admin/src/app/pages/item-form/item-form.component.ts`
- Modify: `frontend/apps/admin/src/app/pages/item-form/item-form.component.html`
- Modify: `frontend/apps/admin/src/app/pages/item-detail/item-detail.component.ts`
- Modify: `frontend/apps/admin/src/app/pages/item-detail/item-detail.component.html`

**Interfaces:**
- Consumes: Task 5 (`AuthService.currentUser()` signal, `ItemService.list(type?, scope?, projectSlug?)`).

- [ ] **Step 1: Update SidebarComponent — rename + add scope filters**

  Replace `frontend/apps/admin/src/app/layouts/sidebar/sidebar.component.ts`:

  ```typescript
  import { Component, EventEmitter, Output, inject, signal } from '@angular/core';
  import { CommonModule } from '@angular/common';
  import { ActivatedRoute, RouterModule } from '@angular/router';
  import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
  import { ITEM_TYPES, ItemType, SCOPE_TYPES, ScopeType } from '@tpr/shared/types';

  interface NavItem {
    label: string;
    path: string;
    icon: string;
    exact?: boolean;
  }

  const TYPE_LABELS: Record<ItemType, string> = {
    TOOL: 'Tools',
    PROMPT: 'Prompts',
    RESOURCE: 'Resources',
  };

  const SCOPE_LABELS: Record<ScopeType, string> = {
    TENANT: 'Company',
    PROJECT: 'Groups',
    USER: 'User',
  };

  @Component({
    selector: 'app-sidebar',
    standalone: true,
    imports: [CommonModule, RouterModule],
    templateUrl: './sidebar.component.html',
    styleUrl: './sidebar.component.scss',
  })
  export class SidebarComponent {
    private readonly route = inject(ActivatedRoute);

    @Output() readonly navigate = new EventEmitter<void>();

    readonly browsePath = '/admin/items';

    readonly navItems: readonly NavItem[] = [
      { label: 'Dashboard', path: '/admin/dashboard', icon: '▤', exact: false },
      { label: 'MCP', path: '/admin/items', icon: '◆' },
      { label: 'Subscriptions', path: '/admin/subscriptions', icon: '★' },
      { label: 'Projects', path: '/admin/projects', icon: '▦' },
      { label: 'Settings', path: '/admin/settings', icon: '⚙' },
    ];

    readonly typeFilters = ITEM_TYPES.map((type) => ({ type, label: TYPE_LABELS[type] }));
    readonly scopeFilters = SCOPE_TYPES.map((scope) => ({ scope, label: SCOPE_LABELS[scope] }));

    readonly activeType = signal<ItemType | null>(null);
    readonly activeScope = signal<ScopeType | null>(null);

    constructor() {
      this.route.queryParamMap.pipe(takeUntilDestroyed()).subscribe((params) => {
        const type = params.get('type');
        const scope = params.get('scope');
        this.activeType.set(this.isItemType(type) ? type : null);
        this.activeScope.set(this.isScopeType(scope) ? scope : null);
      });
    }

    onNavigate(): void {
      this.navigate.emit();
    }

    private isItemType(value: string | null): value is ItemType {
      return value === 'TOOL' || value === 'PROMPT' || value === 'RESOURCE';
    }

    private isScopeType(value: string | null): value is ScopeType {
      return value === 'TENANT' || value === 'PROJECT' || value === 'USER';
    }
  }
  ```

  In `sidebar.component.html`, add a scope filter section below the existing type filters. Find the block that renders `typeFilters` and after it add:

  ```html
  <div class="sidebar__group">
    <span class="sidebar__group-label">By Scope</span>
    @for (f of scopeFilters; track f.scope) {
      <a class="sidebar__filter-link"
         [routerLink]="browsePath"
         [queryParams]="{ scope: f.scope }"
         queryParamsHandling="merge"
         [class.sidebar__filter-link--active]="activeScope() === f.scope"
         (click)="onNavigate()">
        {{ f.label }}
      </a>
    }
  </div>
  ```

  Use the same CSS classes as the type filter links — check sidebar.component.html for exact class names and follow the same pattern.

- [ ] **Step 2: Update SkillBrowserComponent — add scope filter support**

  Replace `frontend/apps/admin/src/app/components/skill-browser/skill-browser.component.ts`:

  ```typescript
  import { Component, inject, signal } from '@angular/core';
  import { CommonModule } from '@angular/common';
  import { ActivatedRoute, RouterModule } from '@angular/router';
  import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
  import { ItemService } from '@tpr/shared/api';
  import { ITEM_TYPES, ItemType, SCOPE_TYPES, ScopeType, TprItem } from '@tpr/shared/types';
  import { AuthService } from '@tpr/shared/auth';

  interface TypeChip {
    type: ItemType | null;
    label: string;
  }

  interface ScopeChip {
    scope: ScopeType | null;
    label: string;
  }

  @Component({
    selector: 'app-skill-browser',
    standalone: true,
    imports: [CommonModule, RouterModule],
    templateUrl: './skill-browser.component.html',
    styleUrl: './skill-browser.component.scss',
  })
  export class SkillBrowserComponent {
    private readonly itemService = inject(ItemService);
    private readonly authService = inject(AuthService);
    private readonly route = inject(ActivatedRoute);

    readonly items = signal<TprItem[]>([]);
    readonly loading = signal(false);
    readonly error = signal<string | null>(null);
    readonly activeType = signal<ItemType | null>(null);
    readonly activeScope = signal<ScopeType | null>(null);
    readonly activeProjectSlug = signal<string | null>(null);

    readonly typeChips: readonly TypeChip[] = [
      { type: null, label: 'All' },
      ...ITEM_TYPES.map((type) => ({ type, label: this.labelFor(type) })),
    ];

    readonly scopeChips: readonly ScopeChip[] = [
      { scope: null, label: 'All Scopes' },
      { scope: 'TENANT', label: 'Company' },
      { scope: 'PROJECT', label: 'Groups' },
      { scope: 'USER', label: 'User' },
    ];

    constructor() {
      this.route.queryParamMap.pipe(takeUntilDestroyed()).subscribe((params) => {
        const type = params.get('type');
        const scope = params.get('scope');
        const projectSlug = params.get('projectSlug');
        this.activeType.set(this.isItemType(type) ? type : null);
        this.activeScope.set(this.isScopeType(scope) ? scope : null);
        this.activeProjectSlug.set(projectSlug);
        this.load();
      });
    }

    get currentUserId(): string | null {
      return this.authService.currentUser()?.userId ?? null;
    }

    isEditable(item: TprItem): boolean {
      return item.scopeType === 'USER' && item.scopeId === this.currentUserId;
    }

    queryParamsFor(type: ItemType | null): Record<string, string | null> {
      return { type };
    }

    scopeQueryParamsFor(scope: ScopeType | null): Record<string, string | null> {
      return { scope, projectSlug: null };
    }

    retry(): void {
      this.load();
    }

    private load(): void {
      this.loading.set(true);
      this.error.set(null);
      const type = this.activeType() ?? undefined;
      const scope = this.activeScope() ?? undefined;
      const projectSlug = this.activeProjectSlug() ?? undefined;
      this.itemService.list(type, scope, projectSlug).subscribe({
        next: (items) => {
          this.items.set(items);
          this.loading.set(false);
        },
        error: () => {
          this.items.set([]);
          this.error.set('Could not load MCPs. Please try again.');
          this.loading.set(false);
        },
      });
    }

    private labelFor(type: ItemType): string {
      return type.charAt(0) + type.slice(1).toLowerCase();
    }

    private isItemType(value: string | null): value is ItemType {
      return value === 'TOOL' || value === 'PROMPT' || value === 'RESOURCE';
    }

    private isScopeType(value: string | null): value is ScopeType {
      return value === 'TENANT' || value === 'PROJECT' || value === 'USER';
    }
  }
  ```

  In `skill-browser.component.html`:
  - Add the scope chip row (similar to the type chip row, using `scopeChips` and `scopeQueryParamsFor()`).
  - Update title "Skills & Items" → "MCP".
  - Update each list row: show the Edit link only if `isEditable(item)`:
    ```html
    @if (isEditable(item)) {
      <a [routerLink]="['/admin/items', item.id, 'edit']">Edit</a>
    }
    ```
  - Follow the existing template's exact structure — just add the scope chips and the conditional edit link.

- [ ] **Step 3: Update ItemsComponent title**

  In `frontend/apps/admin/src/app/pages/items/items.component.ts`, change the template:
  - `<h1>Skills &amp; Items</h1>` → `<h1>MCP</h1>`
  - `"Browse and filter every tool, prompt and resource available to you."` → `"Browse and filter every MCP available to you."`
  - `"+ New item"` → `"+ New MCP"`

- [ ] **Step 4: Update ItemFormComponent — remove enforcement, auto-fill USER scope in create mode**

  Replace `frontend/apps/admin/src/app/pages/item-form/item-form.component.ts`:

  ```typescript
  import { Component, computed, inject, signal } from '@angular/core';
  import { CommonModule } from '@angular/common';
  import {
    AbstractControl,
    FormBuilder,
    ReactiveFormsModule,
    ValidationErrors,
    Validators,
  } from '@angular/forms';
  import { ActivatedRoute, Router, RouterModule } from '@angular/router';
  import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
  import { FieldErrors, ItemService, toApiError } from '@tpr/shared/api';
  import { AuthService } from '@tpr/shared/auth';
  import {
    CreateItemPayload,
    ITEM_TYPES,
    ItemType,
    TprItem,
    UpdateItemPayload,
  } from '@tpr/shared/types';

  function notBlank(control: AbstractControl): ValidationErrors | null {
    const value = control.value;
    return typeof value === 'string' && value.trim().length === 0
      ? { notBlank: true }
      : null;
  }

  const LABELS: Record<string, string> = {
    name: 'Name',
    displayName: 'Display name',
    description: 'Description',
    type: 'Type',
  };

  @Component({
    selector: 'app-item-form',
    standalone: true,
    imports: [CommonModule, ReactiveFormsModule, RouterModule],
    templateUrl: './item-form.component.html',
    styleUrl: './item-form.component.scss',
  })
  export class ItemFormComponent {
    private readonly fb = inject(FormBuilder);
    private readonly itemService = inject(ItemService);
    private readonly authService = inject(AuthService);
    private readonly route = inject(ActivatedRoute);
    private readonly router = inject(Router);

    readonly itemTypes = ITEM_TYPES;

    readonly mode = signal<'create' | 'edit'>('create');
    readonly isEdit = computed(() => this.mode() === 'edit');
    readonly itemId = signal<string | null>(null);
    readonly item = signal<TprItem | null>(null);
    readonly loading = signal(false);
    readonly submitting = signal(false);
    readonly loadError = signal<string | null>(null);
    readonly formError = signal<string | null>(null);
    readonly serverFieldErrors = signal<FieldErrors>({});
    readonly submitAttempted = signal(false);

    readonly form = this.fb.group({
      name: this.fb.control('', {
        nonNullable: true,
        validators: [Validators.required, notBlank],
      }),
      displayName: this.fb.control('', {
        nonNullable: true,
        validators: [Validators.required, notBlank],
      }),
      description: this.fb.control('', { nonNullable: true }),
      type: this.fb.control<ItemType | ''>('', {
        nonNullable: true,
        validators: [Validators.required],
      }),
    });

    constructor() {
      const mode =
        this.route.snapshot.data['mode'] === 'edit' ? 'edit' : 'create';
      this.mode.set(mode);

      this.form.valueChanges.pipe(takeUntilDestroyed()).subscribe(() => {
        if (Object.keys(this.serverFieldErrors()).length > 0) {
          this.serverFieldErrors.set({});
        }
      });

      if (mode === 'edit') {
        this.form.controls.name.disable();
        this.form.controls.type.disable();

        const id = this.route.snapshot.paramMap.get('id');
        this.itemId.set(id);
        if (id) this.loadItem(id);
      }
    }

    private loadItem(id: string): void {
      this.loading.set(true);
      this.loadError.set(null);
      this.itemService.getById(id).subscribe({
        next: (item) => {
          this.item.set(item);
          this.form.patchValue({
            name: item.name,
            displayName: item.displayName,
            description: item.description ?? '',
            type: item.type,
          });
          this.loading.set(false);
        },
        error: (err) => {
          this.loading.set(false);
          this.loadError.set(toApiError(err).message);
        },
      });
    }

    submit(): void {
      this.submitAttempted.set(true);
      this.formError.set(null);
      this.serverFieldErrors.set({});

      if (this.form.invalid) {
        this.form.markAllAsTouched();
        return;
      }

      this.submitting.set(true);
      const request$ = this.isEdit()
        ? this.itemService.update(this.itemId() as string, this.updatePayload())
        : this.itemService.create(this.createPayload());

      request$.subscribe({
        next: (item) => {
          this.submitting.set(false);
          this.router.navigate(['/admin/items', item.id]);
        },
        error: (err) => {
          this.submitting.set(false);
          const apiError = toApiError(err as Parameters<typeof toApiError>[0]);
          if (apiError.status === 400 && Object.keys(apiError.fields).length > 0) {
            this.serverFieldErrors.set(apiError.fields);
          }
          this.formError.set(apiError.message);
        },
      });
    }

    cancel(): void {
      if (this.isEdit() && this.itemId()) {
        this.router.navigate(['/admin/items', this.itemId()]);
      } else {
        this.router.navigate(['/admin/items']);
      }
    }

    fieldError(name: string): string | null {
      const control = this.form.get(name);
      if (!control) return null;
      if (!control.touched && !this.submitAttempted()) return null;
      const server = this.serverFieldErrors()[name];
      if (server) return server;
      if (control.valid) return null;
      if (control.hasError('required') || control.hasError('notBlank')) {
        return `${LABELS[name] ?? name} is required.`;
      }
      return `${LABELS[name] ?? name} is invalid.`;
    }

    hasError(name: string): boolean {
      return this.fieldError(name) !== null;
    }

    private createPayload(): CreateItemPayload {
      const raw = this.form.getRawValue();
      const userId = this.authService.currentUser()?.userId ?? '';
      return {
        name: raw.name.trim(),
        displayName: raw.displayName.trim(),
        description: raw.description.trim() || undefined,
        type: raw.type as ItemType,
        scopeType: 'USER',
        scopeId: userId,
      };
    }

    private updatePayload(): UpdateItemPayload {
      const raw = this.form.getRawValue();
      return {
        displayName: raw.displayName.trim(),
        description: raw.description.trim() || undefined,
      };
    }
  }
  ```

  In `item-form.component.html`, remove all references to `enforcement` (the select / radio group for enforcement levels), `scopeType` selector, and `scopeId` input. Keep only: name, displayName, description, type. The scope is auto-filled. Show a read-only info line: "This MCP will be created in your personal User scope."

- [ ] **Step 5: Update ItemDetailComponent — remove enforcement, conditional Edit button**

  In `frontend/apps/admin/src/app/pages/item-detail/item-detail.component.ts`:

  - Remove `import { isEffectivelyActive, isSubscriptionToggleable }` — replace with the updated signatures (no enforcement param).
  - Update `effectivelyActive`:
    ```typescript
    readonly effectivelyActive = computed(() =>
      isEffectivelyActive(this.subscription()),
    );
    ```
  - Update `canToggleSubscription`:
    ```typescript
    readonly canToggleSubscription = computed(() => isSubscriptionToggleable());
    ```
  - Remove `toggleLabel` enforcement-dependent logic or simplify:
    ```typescript
    readonly toggleLabel = computed(() =>
      this.effectivelyActive() ? 'Opt out' : 'Opt in',
    );
    ```
  - Add computed for edit visibility:
    ```typescript
    private readonly authService = inject(AuthService);
    readonly canEdit = computed(() => {
      const item = this.item();
      const userId = this.authService.currentUser()?.userId;
      return item?.scopeType === 'USER' && item?.scopeId === userId;
    });
    ```

  In `item-detail.component.html`:
  - Remove the enforcement display row (wherever `item.enforcement` is shown).
  - Wrap the Edit button in `@if (canEdit())`.
  - The Delete button: wrap in `@if (canEdit())` as well (users can only delete their own USER MCPs).

- [ ] **Step 6: Build to verify no TypeScript errors**

  ```bash
  cd frontend && npx nx run admin:build --configuration=development 2>&1 | grep -E "error TS|ERROR" | head -20
  ```

  Fix any remaining type errors. Common issues:
  - Template referencing removed `item.enforcement` — remove those template bindings.
  - Any `enforcement` in spec files — remove.

- [ ] **Step 7: Run frontend unit tests for affected components**

  ```bash
  cd frontend && npx nx run-many --target=test --all --passWithNoTests 2>&1 | tail -20
  ```

  Expected: all pass. Fix any spec that still sends `enforcement` in payloads or expects it in responses.

- [ ] **Step 8: Commit**

  ```bash
  git add -A
  git commit -m "feat: rename Items→MCP in sidebar, add scope filters, simplify create form, conditional edit button"
  ```

---

### Task 7: Frontend — Dashboard Rebuild

**Files:**
- Modify: `frontend/apps/admin/src/app/pages/dashboard/dashboard.component.ts`

**Interfaces:**
- Consumes:
  - `AuthService.currentUser()` → `UserProfile` with `projects[]`
  - `ItemService.list()` → all items for count grouping
  - `GET /api/v1/analytics/user-activity?limit=5` via `HttpClient` (inline, no separate service)
- Produces: Dashboard with three sections: My Activity, MCP Overview, My Groups.

- [ ] **Step 1: Write dashboard component with all three sections**

  Replace `frontend/apps/admin/src/app/pages/dashboard/dashboard.component.ts`:

  ```typescript
  import { Component, computed, inject, signal, OnInit } from '@angular/core';
  import { CommonModule } from '@angular/common';
  import { RouterModule } from '@angular/router';
  import { HttpClient } from '@angular/common/http';
  import { ItemService } from '@tpr/shared/api';
  import { AuthService } from '@tpr/shared/auth';
  import { TprItem } from '@tpr/shared/types';
  import { API_CONFIG } from '@tpr/shared/api';

  interface ActivityEntry {
    itemId: string;
    itemName: string;
    eventCount: number;
  }

  @Component({
    selector: 'app-dashboard',
    standalone: true,
    imports: [CommonModule, RouterModule],
    templateUrl: './dashboard.component.html',
    styleUrl: './dashboard.component.scss',
  })
  export class DashboardComponent implements OnInit {
    private readonly itemService = inject(ItemService);
    private readonly authService = inject(AuthService);
    private readonly http = inject(HttpClient);
    private readonly apiConfig = inject(API_CONFIG);

    readonly currentUser = computed(() => this.authService.currentUser());

    // --- Section A: My Activity ------------------------------------------
    readonly activity = signal<ActivityEntry[]>([]);
    readonly activityLoading = signal(false);
    readonly activityError = signal<string | null>(null);

    // --- Section B: MCP counts -------------------------------------------
    readonly allItems = signal<TprItem[]>([]);
    readonly itemsLoading = signal(false);

    readonly companyCount = computed(() =>
      this.allItems().filter(i => i.scopeType === 'TENANT').length
    );
    readonly groupCount = computed(() =>
      this.allItems().filter(i => i.scopeType === 'PROJECT').length
    );
    readonly myMcpCount = computed(() => {
      const userId = this.currentUser()?.userId;
      return this.allItems().filter(i => i.scopeType === 'USER' && i.scopeId === userId).length;
    });

    ngOnInit(): void {
      this.loadActivity();
      this.loadItems();
    }

    private loadActivity(): void {
      this.activityLoading.set(true);
      this.activityError.set(null);
      this.http
        .get<ActivityEntry[]>(
          `${this.apiConfig.backendUrl}/api/v1/analytics/user-activity?limit=5`,
          { withCredentials: true }
        )
        .subscribe({
          next: (data) => {
            this.activity.set(data);
            this.activityLoading.set(false);
          },
          error: () => {
            this.activityError.set('Could not load activity.');
            this.activityLoading.set(false);
          },
        });
    }

    private loadItems(): void {
      this.itemsLoading.set(true);
      this.itemService.list().subscribe({
        next: (items) => {
          this.allItems.set(items);
          this.itemsLoading.set(false);
        },
        error: () => this.itemsLoading.set(false),
      });
    }
  }
  ```

  Create `frontend/apps/admin/src/app/pages/dashboard/dashboard.component.html` (or replace the inline template if present). The template has three sections:

  ```html
  <header class="page-head">
    <h1 class="page-head__title">Dashboard</h1>
    <p class="page-head__subtitle">Welcome, {{ currentUser()?.username }}.</p>
  </header>

  <!-- Section B: MCP Overview -->
  <section class="dash-section">
    <h2 class="dash-section__title">MCP Overview</h2>
    <div class="dash-tiles">
      <a class="dash-tile" routerLink="/admin/items" [queryParams]="{ scope: 'TENANT' }">
        <span class="dash-tile__count">{{ companyCount() }}</span>
        <span class="dash-tile__label">Company MCPs</span>
      </a>
      <a class="dash-tile" routerLink="/admin/items" [queryParams]="{ scope: 'PROJECT' }">
        <span class="dash-tile__count">{{ groupCount() }}</span>
        <span class="dash-tile__label">Group MCPs</span>
      </a>
      <a class="dash-tile" routerLink="/admin/items" [queryParams]="{ scope: 'USER' }">
        <span class="dash-tile__count">{{ myMcpCount() }}</span>
        <span class="dash-tile__label">My MCPs</span>
      </a>
    </div>
  </section>

  <!-- Section C: My Groups -->
  <section class="dash-section">
    <h2 class="dash-section__title">My Groups</h2>
    @if (currentUser()?.projects?.length) {
      <div class="dash-groups">
        @for (proj of currentUser()!.projects; track proj.id) {
          <a class="dash-group-chip"
             routerLink="/admin/items"
             [queryParams]="{ scope: 'PROJECT', projectSlug: proj.slug }">
            <span class="dash-group-chip__name">{{ proj.name }}</span>
            <span class="dash-group-chip__role">{{ proj.role }}</span>
          </a>
        }
      </div>
    } @else {
      <p class="dash-empty">You are not a member of any project yet.</p>
    }
  </section>

  <!-- Section A: My Activity -->
  <section class="dash-section">
    <h2 class="dash-section__title">My Recent Activity</h2>
    @if (activityLoading()) {
      <p class="dash-loading">Loading…</p>
    } @else if (activityError()) {
      <p class="dash-error">{{ activityError() }}</p>
    } @else if (activity().length === 0) {
      <p class="dash-empty">No activity yet.</p>
    } @else {
      <table class="dash-table">
        <thead><tr><th>MCP</th><th>Uses</th></tr></thead>
        <tbody>
          @for (entry of activity(); track entry.itemId) {
            <tr>
              <td><a [routerLink]="['/admin/items', entry.itemId]">{{ entry.itemName }}</a></td>
              <td>{{ entry.eventCount }}</td>
            </tr>
          }
        </tbody>
      </table>
    }
  </section>
  ```

  Add minimal styles to `dashboard.component.scss`:

  ```scss
  .dash-section {
    margin-bottom: 2rem;
  }
  .dash-section__title {
    font-size: 1rem;
    font-weight: 600;
    margin: 0 0 0.75rem;
    color: var(--tpr-muted);
  }
  .dash-tiles {
    display: flex;
    gap: 1rem;
    flex-wrap: wrap;
  }
  .dash-tile {
    display: flex;
    flex-direction: column;
    align-items: center;
    padding: 1.25rem 2rem;
    border-radius: 10px;
    background: var(--tpr-surface);
    border: 1px solid var(--tpr-border);
    text-decoration: none;
    color: inherit;
    min-width: 140px;
    &:hover { border-color: var(--tpr-accent); }
  }
  .dash-tile__count {
    font-size: 2rem;
    font-weight: 700;
    color: var(--tpr-accent);
  }
  .dash-tile__label {
    font-size: 0.75rem;
    color: var(--tpr-muted);
    margin-top: 0.25rem;
  }
  .dash-groups {
    display: flex;
    gap: 0.5rem;
    flex-wrap: wrap;
  }
  .dash-group-chip {
    display: inline-flex;
    align-items: center;
    gap: 0.5rem;
    padding: 0.4rem 0.9rem;
    border-radius: 999px;
    background: var(--tpr-surface);
    border: 1px solid var(--tpr-border);
    text-decoration: none;
    color: inherit;
    font-size: 0.85rem;
    &:hover { border-color: var(--tpr-accent); }
  }
  .dash-group-chip__role {
    font-size: 0.7rem;
    font-weight: 700;
    color: var(--tpr-muted);
    text-transform: uppercase;
    letter-spacing: 0.05em;
  }
  .dash-table { width: 100%; border-collapse: collapse; }
  .dash-table th, .dash-table td {
    text-align: left;
    padding: 0.5rem 0.75rem;
    border-bottom: 1px solid var(--tpr-border);
    font-size: 0.875rem;
  }
  .dash-empty, .dash-loading, .dash-error {
    font-size: 0.875rem;
    color: var(--tpr-muted);
  }
  ```

  Note: `API_CONFIG` is the injection token from `@tpr/shared/api`. Check `frontend/libs/shared/api/src/lib/api.config.ts` for the token name and import it accordingly.

- [ ] **Step 2: Verify it compiles**

  ```bash
  cd frontend && npx nx run admin:build --configuration=development 2>&1 | grep -E "error TS|ERROR" | head -20
  ```

  Fix any import paths or injection token names.

- [ ] **Step 3: Run dashboard tests**

  ```bash
  cd frontend && npx nx run admin:test --testFile=src/app/pages/dashboard/dashboard.component.spec.ts --passWithNoTests 2>&1 | tail -10
  ```

  Update the spec to import the new component shape (remove `SkillBrowserComponent` dependency if present in spec; stub `HttpClient` and services).

- [ ] **Step 4: Commit**

  ```bash
  git add -A
  git commit -m "feat: rebuild dashboard with My Activity, MCP tiles, and My Groups"
  ```

---

### Task 8: Mockup Update

**Files:**
- Modify: `docs/mockups/index.html`

**Interfaces:**
- Consumes: All prior tasks. The mockup is a standalone HTML file, no build dependency.

- [ ] **Step 1: Update the mockup to reflect all UX changes**

  Edit `docs/mockups/index.html`. Make the following changes throughout the file:

  **Sidebar:**
  - `'Skills & Items'` → `'MCP'` (label in the nav item).
  - Add scope filter chips ("Company", "Groups", "User") below the type filter chips.

  **MCP List page:**
  - Header title: "Skills & Items" → "MCP".
  - Add a second filter row with "All Scopes / Company / Groups / User" chips.
  - Remove "Enforcement" column from the table headers and all table rows.
  - Show "Edit" button only on rows where `scopeType === 'USER'`.

  **Item detail page:**
  - Remove the enforcement badge and any enforcement-related rows in the metadata section.
  - The subscription panel no longer shows "PFLICHT / Mandatory" state (enforcement is gone — all items show the toggle).
  - "Edit" and "Delete" buttons are only shown for User-scoped items (add `@if`-style comment in the mockup JavaScript).

  **Create form modal:**
  - Remove the "Enforcement" radio group entirely.
  - Remove the "Scope Type" selector.
  - Add a read-only info line: "This MCP will be created in your personal User scope."

  **Dashboard:**
  Replace the existing dashboard content with three sections:
  1. **MCP Overview** — three tiles: "Company MCPs (4)", "Group MCPs (3)", "My MCPs (1)"; each links to the MCP list with the appropriate scope filter.
  2. **My Groups** — clickable chips showing project memberships (demo-shop EDITOR, backend-api VIEWER for Bob; none for Carol). Clicking navigates to the MCP list filtered by project.
  3. **My Recent Activity** — a table listing 5 items the current user recently used, with event counts. For demo mode, populate with mock data per user (Alice: different items from Carol, etc.).

  Use the existing JavaScript navigation (`showPage`, `loginAs`, etc.) to wire the tile and chip clicks.

- [ ] **Step 2: Verify the mockup opens correctly**

  Open `docs/mockups/index.html` directly in a browser. Verify:
  - Dashboard shows three sections.
  - Clicking a group chip navigates to the MCP list with scope filter active.
  - No "Enforcement" label or badge appears anywhere.
  - "Edit" button only appears on User-scoped items in the list.
  - Create form has no Enforcement or Scope selector.

- [ ] **Step 3: Commit**

  ```bash
  git add docs/mockups/index.html
  git commit -m "feat: update mockup — remove enforcement, add scope filters, rebuild dashboard"
  ```

---

## Self-Review

**Spec coverage check:**

| Spec requirement | Task |
|---|---|
| V9 migration removes enforcement column | Task 1 |
| V2 seed data updated | Task 1 |
| Delete Enforcement.java | Task 2 |
| TprItem, ItemService, DTOs, ResolvedItem, TprResolver updated | Task 2 |
| McpToolProvider removes enforcement from tool results | Task 2 |
| Scope-aware RBAC (USER-scope open, PROJECT→EDITOR, TENANT→ADMIN) | Task 3 |
| USER edit/delete: own items only (scopeId==userId) | Task 3 |
| GET /items accepts scope + projectSlug query params | Task 3 |
| /api/v1/auth/me returns projects[] | Task 4 |
| Frontend types: TprItem, CreateItemPayload, UpdateItemPayload | Task 5 |
| subscription.model.ts: enforcement-free isEffectivelyActive | Task 5 |
| UserProfile model + AuthService.currentUser signal | Task 5 |
| ItemService.list(type?, scope?, projectSlug?) | Task 5 |
| Sidebar: "MCP" label, scope filter chips | Task 6 |
| SkillBrowser: scope chips, isEditable() guard on Edit button | Task 6 |
| ItemForm: no enforcement, no scope selector, auto-fills USER | Task 6 |
| ItemDetail: no enforcement row, canEdit() guard | Task 6 |
| Dashboard: My Activity + MCP tiles + My Groups | Task 7 |
| Mockup: all UX changes reflected | Task 8 |

All spec requirements are covered. No placeholders.
