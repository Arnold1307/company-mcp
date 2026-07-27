/**
 * Subscription domain model, mirroring the JSON shape returned by the backend
 * `de.papplic.ccr.portal.SubscriptionController#toMap`.
 *
 * A subscription is the *user's explicit override* of an item's default
 * behaviour. Absence of a subscription means "use the default": items are
 * active unless explicitly opted out.
 */
export interface Subscription {
  id: string;
  itemId: string;
  optedIn: boolean;
}

/** Request body for `PUT /api/v1/items/{itemId}/subscription`. */
export interface SetSubscriptionPayload {
  optedIn: boolean;
}

/**
 * The three states the subscription panel can render for an item:
 *  - `OPTED_IN`  — an explicit opt-in record exists.
 *  - `OPTED_OUT` — an explicit opt-out record exists.
 *  - `NONE`      — no record; the item default applies (active).
 */
export type SubscriptionState = 'OPTED_IN' | 'OPTED_OUT' | 'NONE';

/** Derives the {@link SubscriptionState} for a possibly-absent subscription. */
export function subscriptionState(
  subscription: Subscription | null | undefined,
): SubscriptionState {
  if (!subscription) {
    return 'NONE';
  }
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
