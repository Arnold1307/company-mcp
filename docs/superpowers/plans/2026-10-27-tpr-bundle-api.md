# Server-side bundle import and export

## Goal

Keep the existing JSON bundle format while moving item export and multi-write import to the API. Imports run in one database transaction and support a no-write dry run with a conflict report.

## Scope

- `GET /api/v1/items/{itemId}/export` returns item metadata and all versions in the existing bundle format.
- `POST /api/v1/items/import?dryRun=true|false` validates and reports conflicts; a normal import creates the item and versions atomically.
- The item page downloads the server response. The catalog page sends the selected file to the import endpoint.
- Preserve lifecycle and channel values and keep audit events in the same transaction as imported writes.

## Verification

- Integration tests cover export contents, dry-run without writes, successful import, rollback on a late failure, and scope authorization.
- Run backend tests and admin frontend tests/build/lint.
