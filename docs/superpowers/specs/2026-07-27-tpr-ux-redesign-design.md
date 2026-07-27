# TPR-Platform UX Redesign — Design Spec

**Date:** 2026-07-27  
**Branch:** `feat/tpr-platform-stage-2`  
**Status:** Approved

---

## Goal

Reshape the TPR-Platform portal into a user-centric "MCP" workspace: remove the `enforcement` concept entirely from the system, restrict item creation to USER-scoped MCPs for regular users, rename the "Items" navigation to "MCP", add scope filters to the list, and rebuild the Dashboard to show the authenticated user's own activity and group memberships.

---

## Scope

Single "big-bang" PR — all changes land together. No phased migration.

---

## 1. Database

### Migration V9

File: `backend/src/main/resources/db/migration/V9__remove_enforcement.sql`

```sql
-- Remove enforcement column; all existing rows are affected.
-- The resolver will henceforth include all items unconditionally.
ALTER TABLE tpr_item DROP COLUMN enforcement;
```

Existing seed data (`V2__seed_testdata.sql`) must be updated: remove the `enforcement` column from every `INSERT INTO tpr_item` statement and its column list.

---

## 2. Backend

### 2.1 Remove Enforcement

**Delete:** `de.papplic.ccr.catalog.Enforcement` (Java enum class — remove file entirely)

**Modify `TprItem.java`:**
- Remove `@Column(name = "enforcement")` field `private Enforcement enforcement`

**Modify `CreateItemRequest.java`:**
- Remove `@NotNull Enforcement enforcement` field

**Modify `UpdateItemRequest.java`:**
- Remove `Enforcement enforcement` field

**Modify `ItemController.toMap()`:**
- Remove `"enforcement"` key from the returned map

**Modify `TprResolver.java`:**
- Remove all branches that filter on PFLICHT / STANDARD / OPTIONAL
- All items in the computed scope set are unconditionally included
- The resolver logic simplifies to: collect all items for (USER → PROJECT → TENANT) scopes and deduplicate by name (USER wins over PROJECT wins over TENANT)

### 2.2 Permission Model (Scope-Aware Create/Edit)

**Modify `ItemController`:**

`POST /api/v1/items` — scope-dependent check:

```java
switch (request.getScopeType()) {
    case TENANT  -> rbacAuthorizer.requireAdmin(p.tenantId(), p);
    case PROJECT -> rbacAuthorizer.requireEditor(request.getScopeId(), p);
    case USER    -> { /* any authenticated user — no role check */ }
}
```

`PUT /api/v1/items/{itemId}` — for USER-scoped items, additionally verify ownership:

```java
if (item.getScopeType() == ScopeType.USER) {
    if (!item.getScopeId().equals(p.userId())) {
        throw new ForbiddenException("You can only edit your own User-scoped MCPs");
    }
} else if (item.getScopeType() == ScopeType.TENANT) {
    rbacAuthorizer.requireAdmin(p.tenantId(), p);
} else {
    rbacAuthorizer.requireEditor(item.getScopeId(), p);
}
```

`DELETE /api/v1/items/{itemId}` — same ownership/role logic as PUT.

### 2.3 Extended `/api/v1/auth/me`

**Modify `OAuth2CallbackController.describe()`:**

For `TprPrincipal`, add a `projects` array to the response body:

```java
// load role_bindings scoped to PROJECT for this user
List<RoleBinding> projectBindings = roleBindingRepository
    .findByUserIdAndScopeType(p.userId(), ScopeType.PROJECT);
List<Map<String, Object>> projects = projectBindings.stream()
    .map(rb -> {
        Project proj = projectRepository.findById(rb.getScopeId()).orElse(null);
        if (proj == null) return null;
        return Map.of(
            "id",   rb.getScopeId().toString(),
            "slug", proj.getSlug(),
            "name", proj.getName(),
            "role", rb.getRole().name()
        );
    })
    .filter(Objects::nonNull)
    .toList();
body.put("projects", projects);
```

This requires injecting `RoleBindingRepository` and a `ProjectRepository` (or equivalent) into `OAuth2CallbackController`. Both already exist.

**New `RoleBindingRepository` method:**
```java
List<RoleBinding> findByUserIdAndScopeType(UUID userId, ScopeType scopeType);
```

---

## 3. Frontend

### 3.1 Shared Types (`frontend/libs/shared/types`)

**Modify `item.model.ts`:**
- Remove `Enforcement` type
- Remove `ENFORCEMENTS` constant
- Remove `enforcement` field from `TprItem`
- Remove `enforcement` field from `CreateItemPayload` (also remove `scopeType`, `scopeId` — they are now auto-filled by the frontend based on the current user)
- Remove `enforcement` field from `UpdateItemPayload`

**New `UserProfile` model** (new file `frontend/libs/shared/types/src/lib/models/user-profile.model.ts`):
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

### 3.2 Auth Service

**Modify `AuthService`:**
- Add `currentUser = signal<UserProfile | null>(null)`
- After successful `checkSession()`, parse the `/me` response into `UserProfile` and store it in the signal
- Expose `currentUser()` as a readable signal for other components

### 3.3 Sidebar

**Modify `sidebar.component.ts`:**
- Change nav item: `{ label: 'MCP', path: '/admin/items', icon: '◆' }` (was `'Skills & Items'`)
- Add second filter group below the type filters: scope filters

```typescript
readonly scopeFilters: readonly { scope: ScopeType; label: string }[] = [
  { scope: 'TENANT',  label: 'Company' },
  { scope: 'PROJECT', label: 'Groups'  },
  { scope: 'USER',    label: 'User'    },
];
```

Scope filter links navigate to `/admin/items?scope=<SCOPE>`. The active scope is read from the `scope` query parameter (same pattern as `activeType`).

### 3.4 MCP List (`items.component`)

**Modify `items.component.ts`:**
- Read `scope` query parameter alongside `type`
- Pass `scope` as filter to `ItemService.list()` (add `scope?: ScopeType` parameter)
- Show "New MCP" button — routes to `/admin/items/new`
- Show "Edit" button on each row **only if** `item.scopeType === 'USER'` (and optionally `item.scopeId === currentUser.userId`)

**Modify `ItemService.list()`:**
```typescript
list(type?: ItemType, scope?: ScopeType): Observable<TprItem[]> {
  const params: Record<string, string> = {};
  if (type)  params['type']  = type;
  if (scope) params['scope'] = scope;
  return this.http.get<TprItem[]>(`${this.baseUrl}/items`, { params });
}
```

Backend `GET /api/v1/items` already accepts `?type=`; add `?scope=` parameter support:

```java
@GetMapping
public Mono<List<Map<String, Object>>> list(
    @AuthenticationPrincipal TprPrincipal p,
    @RequestParam(required = false) String type,
    @RequestParam(required = false) String scope) {
  return Mono.fromCallable(() -> {
    List<TprItem> items = itemService.findAll(p.tenantId());
    if (type  != null) items = items.stream().filter(i -> i.getType().name().equals(type)).toList();
    if (scope != null) items = items.stream().filter(i -> i.getScopeType().name().equals(scope)).toList();
    return items.stream().map(this::toMap).toList();
  }).subscribeOn(virtualScheduler);
}
```

### 3.5 Create Form (`item-form.component`)

**Modify `item-form.component.ts` (create mode):**
- Remove `enforcement` form control
- Remove `scopeType` form control (always `USER`)
- Remove `scopeId` form control (set to `authService.currentUser().userId`)
- `createPayload()` returns:
  ```typescript
  { name, displayName, description, type: 'TOOL'|'PROMPT'|'RESOURCE', scopeType: 'USER', scopeId: currentUser.userId }
  ```

**Edit mode** remains for USER-scoped items only:
- Remove `enforcement` form control
- `updatePayload()` returns `{ displayName, description }`

### 3.6 Dashboard (`dashboard.component`)

**Rebuild `dashboard.component.ts`** — three sections:

**Section A — My Activity** (`GET /api/v1/analytics/user-activity?limit=5`):
- List of up to 5 items the current user has recently used
- Columns: item name (clickable → detail page), event count
- Empty state: "No activity yet."

**Section B — MCP Overview** (`GET /api/v1/items` × 3 scope filters, or a single call + client-side grouping):
- Three stat tiles:
  - "Company MCPs" (count where `scopeType === 'TENANT'`) → click → `/admin/items?scope=TENANT`
  - "Group MCPs" (count where `scopeType === 'PROJECT'`) → click → `/admin/items?scope=PROJECT`
  - "My MCPs" (count where `scopeType === 'USER' && scopeId === currentUser.userId`) → click → `/admin/items?scope=USER`
- Implementation: single `GET /api/v1/items` call, group client-side

**Section C — My Groups** (from `authService.currentUser().projects`):
- Rendered as clickable chips/cards
- Each chip shows project name + role badge (ADMIN / EDITOR / VIEWER)
- Click → `/admin/items?scope=PROJECT&projectSlug=<slug>` (adds projectSlug param to the MCP list filter)
- Empty state: "You are not a member of any project yet."

**Note on projectSlug filter:** The backend `GET /api/v1/items` needs an additional `projectSlug` query param to filter PROJECT-scoped items by a specific project. Add this alongside `scope`:

```java
if (projectSlug != null) {
  UUID projectId = projectService.findBySlug(p.tenantId(), projectSlug).getId();
  items = items.stream().filter(i -> projectId.equals(i.getScopeId())).toList();
}
```

### 3.7 Item Detail (`item-detail.component`)

- Remove `enforcement` display row
- "Edit" button visible only if `item.scopeType === 'USER'`

---

## 4. Mockup Update

Update `docs/mockups/index.html`:
- Remove Enforcement badges throughout
- Rename "Items" → "MCP" in sidebar
- Add scope filter chips to MCP list
- Rebuild Dashboard to show My Activity + MCP tiles + My Groups

---

## 5. Test Coverage

### Backend

**`MigrationTest`:** V9 runs cleanly against Testcontainers Postgres.

**`RestApiIntegrationTest`:**
- `carol` (VIEWER) `POST /api/v1/items` with `scopeType=USER` → **201** (new: previously 403)
- `carol` `POST /api/v1/items` with `scopeType=TENANT` → **403**
- `carol` `PUT /api/v1/items/{carolsItem}` (own USER-scoped) → **200**
- `carol` `PUT /api/v1/items/{alicesItem}` (someone else's USER-scoped) → **403**
- No request/response body contains `enforcement`

**`TprResolverIntegrationTest`:**
- Remove all enforcement-based assertions
- All items for the applicable scope set are returned unconditionally
- Scope precedence (USER > PROJECT > TENANT) still applies

**`McpIntegrationTest`:** No enforcement in tool results.

### Frontend

**`item-form.component.spec.ts`:**
- No enforcement control present in create form
- Scope selector absent; payload has `scopeType: 'USER'`

**`sidebar.component.spec.ts`:**
- Nav item label is "MCP"
- Scope filter chips render Company / Groups / User

---

## 6. Sequence of Changes (for implementer orientation)

1. `V9__remove_enforcement.sql` + update `V2__seed_testdata.sql`
2. Backend: remove `Enforcement` enum + all references (entity, DTOs, controller map)
3. Backend: update resolver (remove enforcement logic)
4. Backend: scope-aware RBAC in `ItemController`
5. Backend: extend `/api/v1/auth/me` with `projects[]`
6. Backend: add `scope`/`projectSlug` query params to `GET /api/v1/items`
7. Frontend: `item.model.ts` cleanup + new `user-profile.model.ts`
8. Frontend: `AuthService` — store `UserProfile`
9. Frontend: Sidebar — rename + scope filters
10. Frontend: MCP list — scope filter wiring
11. Frontend: Create form — remove enforcement + auto-fill USER scope
12. Frontend: Dashboard — rebuild with 3 sections
13. Frontend: Item detail — remove enforcement row, conditional Edit button
14. Update `docs/mockups/index.html`
15. Tests

---

## 7. Explicit Non-Goals

- URL paths stay as `/admin/items` (no route rename)
- No dedicated project detail page
- No changes to Subscription page layout (enforcement display removed there too, but no UX redesign)
- No changes to Version lifecycle
- Swagger/OpenAPI docs updated automatically via annotation cleanup — no manual OpenAPI YAML
