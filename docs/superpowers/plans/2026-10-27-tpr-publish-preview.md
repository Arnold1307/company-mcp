# Implementation Plan: Task 2.5 — Publish-Vorschau (Simulated Resolve & Pre-Publish Diff)

## Goal
Enable users and administrators to preview the impact of publishing a `DRAFT` version before committing the change.
The backend endpoint `GET /api/v1/resolve?projectSlug&simulateVersionId=` computes the effective MCP item set as if the specified draft version were already `PUBLISHED`.
The UI displays the diff between "Ist" (current effective set) and "Soll" (simulated effective set) with impact analysis (New item, Version upgrade, or Shadowed by higher scope).

## User Review Required
No breaking database changes or migrations required; uses existing `resolve` semantics with optional simulation.

## Proposed Changes

### Backend

#### 1. `backend/src/main/java/de/papplic/ccr/resolution/TprResolver.java`
- Overload `resolve(UUID tenantId, UUID userId, UUID projectId)` to delegate to `resolve(tenantId, userId, projectId, null)`.
- Implement `resolve(UUID tenantId, UUID userId, UUID projectId, UUID simulateVersionId)`:
  - When `simulateVersionId != null`, bypass and do not update `ResolutionCache`.
  - In `doResolve`, load the simulated `TprItemVersion` and its `TprItem`, validating tenant boundaries.
  - If the simulated item is in scope, ensure it participates in scope precedence resolution.
  - If the simulated item is the winner for its name, use the simulated version instead of querying for a `PUBLISHED` version.

#### 2. `backend/src/main/java/de/papplic/ccr/portal/ResolveController.java`
- Accept `@RequestParam(required = false) UUID simulateVersionId`.
- Pass `simulateVersionId` to `resolver.resolve(p.tenantId(), p.userId(), projectId, simulateVersionId)`.
- Include `"versionId"` in the response map.

#### 3. `backend/src/test/java/de/papplic/ccr/portal/ResolveApiIntegrationTest.java`
- Test normal resolution.
- Test simulation with draft version: item appears with draft version number and simulated versionId.
- Test simulation with version upgrade: replaces existing published version in effective set.
- Test simulation with shadowed item: higher scope still wins.
- Test non-existent version returns 404.
- Test cross-tenant simulation returns 403.

### Frontend

#### 4. `frontend/libs/shared/types/src/lib/models/project.model.ts`
- Add `versionId?: string;` to `ResolvedMcpItem`.

#### 5. `frontend/libs/shared/api/src/lib/services/project.service.ts`
- Update `resolveEffectiveSet(projectSlug?: string | null, simulateVersionId?: string | null): Observable<ResolvedMcpItem[]>`.
- Append `simulateVersionId` query parameter if provided.

#### 6. `frontend/apps/admin/src/app/pages/item-detail/item-detail.component.ts` & `.html` & `.scss`
- When clicking "Publish" on a draft version, open the Publish Preview modal.
- Fetch current effective set and simulated effective set in parallel via `forkJoin`.
- Render Ist vs Soll comparison:
  - Impact badge: `NEW` (item newly available), `UPDATE` (version upgraded), `UNCHANGED`, or `SHADOWED` (item hidden by higher scope).
  - Version comparison: previous version -> simulated version.
  - Table of changes across effective items.
- "Cancel" and "Confirm & Publish" buttons.

## Verification Plan
1. Backend Tests:
   `mvn test -Dtest=ResolveApiIntegrationTest,TprResolverIntegrationTest,RestApiIntegrationTest`
2. Full Backend Suite:
   `mvn test`
3. Frontend Unit Tests & Build:
   `npx nx test admin --runInBand`
   `npx nx build admin --configuration=production`