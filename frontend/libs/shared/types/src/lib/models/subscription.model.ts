import { Enforcement } from './item.model';

/**
 * Subscription domain model, mirroring the JSON shape returned by the backend
 * `de.papplic.ccr.portal.SubscriptionController#toMap`.
 *
 * A subscription is the *user's explicit override* of an item's default
 * enforcement behaviour. Absence of a subscription means "use the default":
 * `STANDARD` items are on, `OPTIONAL` items are off, `PFLICHT` items are always
 * on regardless.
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
 *  - `NONE`      — no record; the item's enforcement default applies.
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

/**
 * Whether an item is currently part of the user's effective set, combining the
 * item's {@link Enforcement} default with any explicit subscription override.
 *
 *  - `PFLICHT`  — always active; a subscription record cannot switch it off.
 *  - `STANDARD` — active unless explicitly opted out.
 *  - `OPTIONAL` — inactive unless explicitly opted in.
 */
export function isEffectivelyActive(
  enforcement: Enforcement,
  subscription: Subscription | null | undefined,
): boolean {
  if (enforcement === 'PFLICHT') {
    return true;
  }
  const state = subscriptionState(subscription);
  if (state === 'NONE') {
    return enforcement === 'STANDARD';
  }
  return state === 'OPTED_IN';
}

/**
 * Whether the user may change their subscription for an item. `PFLICHT` items
 * are mandatory and expose no toggle at all.
 */
export function isSubscriptionToggleable(enforcement: Enforcement): boolean {
  return enforcement !== 'PFLICHT';
}
