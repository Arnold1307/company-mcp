# Task 2.3: Tenant audit log

## Goal

Record one immutable event for each successful write to catalog items, versions, memberships, and personal access tokens. Tenant admins can search events; item detail includes an item-filtered history.

## Data and access

- Add `audit_event` with `tenant_id`, `actor_id`, `action`, `target_type`, `target_id`, JSONB `details`, and timestamp.
- Enable and force tenant RLS using the standard `NULLIF(current_setting('app.current_tenant_id', true), '')::uuid` policy.
- `GET /api/v1/audit` is tenant-admin-only; filters: `from`, `to`, `actor`, and `targetId`; newest first, bounded to 500 entries.
- Events are written within the same transaction as the mutation. Do not store version/token secrets or full item/version content in `details`.

## Events

- Items: created, updated, deleted.
- Versions: created, edited, discarded, published, deprecated, archived, rolled back.
- Membership: role set/changed and role removed.
- Tokens: created and revoked.

## UI

- Add an admin-only `/admin/audit` page with date and actor filters.
- Add an admin-only `History` tab/section to item detail, filtered by target item.

## Verification

1. Add integration tests for one event per representative mutation in each category and `403` for a non-admin audit reader.
2. Verify tenant RLS isolation through the existing integration harness.
3. Run the full backend and frontend test suites, Admin lint, and build.
