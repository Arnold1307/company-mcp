import { Injectable, inject } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { Observable, map } from 'rxjs';
import { SetSubscriptionPayload, Subscription } from '@tpr/shared/types';
import { API_CONFIG } from '../api.config';

/**
 * REST client for the subscription endpoints.
 *
 * Reads are collection-scoped (`GET /api/v1/subscriptions` returns *this user's*
 * records — the backend derives the user from the authenticated principal),
 * while writes are nested under the item
 * (`PUT|DELETE /api/v1/items/{itemId}/subscription`).
 */
@Injectable({ providedIn: 'root' })
export class SubscriptionService {
  private readonly http = inject(HttpClient);
  private readonly config = inject(API_CONFIG);

  private get listUrl(): string {
    return `${this.config.backendUrl}/api/v1/subscriptions`;
  }

  private itemUrl(itemId: string): string {
    return `${this.config.backendUrl}/api/v1/items/${itemId}/subscription`;
  }

  /** Lists every subscription record belonging to the current user. */
  list(): Observable<Subscription[]> {
    return this.http.get<Subscription[]>(this.listUrl);
  }

  /**
   * Fetches the current user's subscription for one item, or `null` when no
   * explicit record exists (the item's enforcement default then applies).
   *
   * The backend exposes no per-item read endpoint, so this filters the user's
   * (small) subscription collection client-side.
   */
  getForItem(itemId: string): Observable<Subscription | null> {
    return this.list().pipe(
      map((subs) => subs.find((s) => s.itemId === itemId) ?? null),
    );
  }

  /**
   * Sets the explicit opt-in / opt-out flag for an item
   * (`PUT /api/v1/items/{itemId}/subscription`). Creates the record when absent
   * and updates it otherwise.
   */
  set(itemId: string, optedIn: boolean): Observable<Subscription> {
    const payload: SetSubscriptionPayload = { optedIn };
    return this.http.put<Subscription>(this.itemUrl(itemId), payload);
  }

  /** Opts the user in to an item. Shorthand for `set(itemId, true)`. */
  optIn(itemId: string): Observable<Subscription> {
    return this.set(itemId, true);
  }

  /** Opts the user out of an item. Shorthand for `set(itemId, false)`. */
  optOut(itemId: string): Observable<Subscription> {
    return this.set(itemId, false);
  }

  /**
   * Removes the explicit subscription record entirely, reverting the item to
   * its enforcement default (`DELETE /api/v1/items/{itemId}/subscription`).
   */
  remove(itemId: string): Observable<void> {
    return this.http.delete<void>(this.itemUrl(itemId));
  }
}
