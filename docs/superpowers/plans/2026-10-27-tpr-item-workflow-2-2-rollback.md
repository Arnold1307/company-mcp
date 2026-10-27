# Task 2.2: Roll back to a deprecated version

## Goal

Allow an authorized item editor to restore a `DEPRECATED` version as the current `PUBLISHED` version.

## API and state rules

- `PUT /api/v1/items/{itemId}/versions/{versionId}/republish` returns the restored version.
- The selected version must belong to the requested item and caller tenant.
- Existing item-scope write authorization applies.
- Only `DEPRECATED` versions may be republished; other states return `409 Conflict`.
- The current `PUBLISHED` version in the same channel becomes `DEPRECATED` before the selected version becomes `PUBLISHED`, preserving the partial unique index.
- Resolution cache entries for the tenant are invalidated after the lifecycle change.

## Verification

1. Add controller integration coverage for editor success, non-editor `403`, and non-deprecated `409`.
2. Warm a user's effective set cache, publish a new version, and verify `load_skill` returns its content.
3. Republish the former version and verify `load_skill` returns the restored content, proving cache invalidation.
4. Restore shared seed state after the test and run the full backend suite.

## Review focus

- Tenant and item ownership checks run before lifecycle mutation.
- The partial unique constraint never observes two `PUBLISHED` versions in one item/channel.
- Rollback invalidates cached effective sets.
