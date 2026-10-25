/**
 * Version domain model, mirroring the JSON shape returned by the backend
 * `de.papplic.ccr.portal.VersionController#toMap`.
 */

/**
 * Immutable lifecycle state of a version. Mirrors backend {@code Lifecycle}.
 * Transitions are strictly forward-only:
 * `DRAFT → PUBLISHED → DEPRECATED → ARCHIVED`, and only one version per channel
 * may be `PUBLISHED` at a time.
 */
export type Lifecycle = 'DRAFT' | 'PUBLISHED' | 'DEPRECATED' | 'ARCHIVED';

/**
 * Encoding of a version's payload. Mirrors backend {@code ContentType}.
 * Legacy short values (`MARKDOWN`, `TEXT`, `JSON`) are preserved in the union
 * for backward compatibility with older test fixtures.
 */
export type ContentType =
  | 'TOOL_DEFINITION'
  | 'PROMPT_TEMPLATE'
  | 'RESOURCE_TEXT'
  | 'SKILL_MARKDOWN'
  | 'MARKDOWN'
  | 'TEXT'
  | 'JSON';

/** Canonical backend {@link ContentType} values in display order. */
export const CONTENT_TYPES: readonly ContentType[] = [
  'PROMPT_TEMPLATE',
  'TOOL_DEFINITION',
  'RESOURCE_TEXT',
  'SKILL_MARKDOWN',
];

/** Release channel a version belongs to. Mirrors backend {@code Channel}. */
export type Channel = 'STABLE' | 'BETA';

/**
 * A single immutable revision of a catalog item, as returned by
 * `GET /api/v1/items/{itemId}/versions`.
 */
export interface TprItemVersion {
  id: string;
  versionNumber: string;
  channel: Channel;
  lifecycle: Lifecycle;
  contentType: ContentType;
  content: string;
}

/** Request body for `POST /api/v1/items/{itemId}/versions`. */
export interface CreateVersionPayload {
  versionNumber: string;
  contentType: ContentType;
  content: string;
}

/**
 * Lifecycle states in pipeline order. Handy for sorting version history so the
 * most relevant states (`PUBLISHED`, then `DRAFT`) surface first.
 */
export const LIFECYCLES: readonly Lifecycle[] = [
  'DRAFT',
  'PUBLISHED',
  'DEPRECATED',
  'ARCHIVED',
];

/**
 * Picks the single `PUBLISHED` version out of an item's version list, or `null`
 * when the item has no published revision yet (draft-only items).
 */
export function findPublished(
  versions: readonly TprItemVersion[],
): TprItemVersion | null {
  return versions.find((v) => v.lifecycle === 'PUBLISHED') ?? null;
}
