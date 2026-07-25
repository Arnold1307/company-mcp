/**
 * Domain model shared between the admin portal and (future) public web app.
 *
 * These interfaces mirror the JSON shape returned by the Spring Boot backend
 * (`de.papplic.ccr.portal.ItemController#toMap`). They are intentionally plain
 * data contracts — no behaviour — so the API layer can deserialize responses
 * into strongly typed objects.
 */

/** Kind of catalog entry. Mirrors backend {@code ItemType}. */
export type ItemType = 'TOOL' | 'PROMPT' | 'RESOURCE';

/** Scope at which an item is defined. Mirrors backend {@code ScopeType}. */
export type ScopeType = 'TENANT' | 'PROJECT' | 'USER';

/**
 * How strongly an item is applied to a user's effective set. Mirrors backend
 * {@code Enforcement}:
 *  - `PFLICHT`   — mandatory, always present, cannot be opted out.
 *  - `STANDARD`  — on by default, may be opted out.
 *  - `OPTIONAL`  — off by default, may be opted in.
 */
export type Enforcement = 'PFLICHT' | 'STANDARD' | 'OPTIONAL';

/** A Tool / Prompt / Resource catalog entry as returned by `/api/v1/items`. */
export interface TprItem {
  id: string;
  name: string;
  displayName: string;
  description: string;
  type: ItemType;
  scopeType: ScopeType;
  enforcement: Enforcement;
}

/** The three item types in display order, handy for building filter controls. */
export const ITEM_TYPES: readonly ItemType[] = ['TOOL', 'PROMPT', 'RESOURCE'];
