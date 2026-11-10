/**
 * Domain model shared between the admin portal and (future) public web app.
 *
 * These interfaces mirror the JSON shape returned by the Spring Boot backend
 * (`de.papplic.ccr.portal.ItemController#toMap`). They are intentionally plain
 * data contracts — no behaviour — so the API layer can deserialize responses
 * into strongly typed objects.
 */

import { Channel, ContentType, Lifecycle } from './version.model';

/** Kind of catalog entry. Mirrors backend {@code ItemType}. */
export type ItemType = 'TOOL' | 'PROMPT' | 'RESOURCE';

/** Scope at which an item is defined. Mirrors backend {@code ScopeType}. */
export type ScopeType = 'TENANT' | 'PROJECT' | 'USER';

/** A Tool / Prompt / Resource catalog entry as returned by `/api/v1/items`. */
export interface TprItem {
  id: string;
  name: string;
  displayName: string;
  description: string;
  type: ItemType;
  scopeType: ScopeType;
  scopeId: string;
}

/** The three item types in display order, handy for building filter controls. */
export const ITEM_TYPES: readonly ItemType[] = ['TOOL', 'PROMPT', 'RESOURCE'];

/** The three scopes in display order, for building scope selectors. */
export const SCOPE_TYPES: readonly ScopeType[] = ['TENANT', 'PROJECT', 'USER'];

/** Generic paginated response with header-derived metadata. */
export interface PagedResponse<T> {
  items: T[];
  totalCount: number;
  totalPages: number;
  page: number;
  size: number;
}

/** Portable bundle format for exporting and importing MCP catalog items. */
export interface ItemBundle {
  formatVersion: string;
  exportedAt: string;
  item: {
    name: string;
    displayName: string;
    description?: string;
    type: ItemType;
    scopeType: ScopeType;
    scopeId?: string;
  };
  versions?: Array<{
    versionNumber: string;
    channel?: Channel;
    lifecycle?: Lifecycle;
    contentType: ContentType;
    content: string;
  }>;
}

export interface BundleImportResult {
  imported: boolean;
  dryRun: boolean;
  itemId: string | null;
  conflicts: string[];
}

/**
 * Request body for `POST /api/v1/items`. Mirrors backend
 * {@code de.papplic.ccr.portal.dto.CreateItemRequest}: every field except
 * {@link description} is required server-side.
 *
 * {@link scopeId} is the UUID of the owning tenant / project / user, matched to
 * {@link scopeType}.
 */
export interface CreateItemPayload {
  name: string;
  displayName: string;
  description?: string;
  type: ItemType;
  scopeType: ScopeType;
  scopeId: string;
}

/**
 * Request body for `PUT /api/v1/items/{itemId}`. Mirrors backend
 * {@code de.papplic.ccr.portal.dto.UpdateItemRequest}: only the mutable
 * attributes (display name, description) are accepted — name, type and scope
 * are immutable once an item exists.
 */
export interface UpdateItemPayload {
  displayName: string;
  description?: string;
}
