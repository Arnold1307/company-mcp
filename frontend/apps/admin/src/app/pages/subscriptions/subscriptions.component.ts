import { Component, computed, inject, signal } from '@angular/core';
import { CommonModule } from '@angular/common';
import { RouterModule } from '@angular/router';
import { forkJoin } from 'rxjs';
import { ItemService, SubscriptionService, toApiError } from '@tpr/shared/api';
import {
  SCOPE_TYPES,
  ScopeType,
  Subscription,
  TprItem,
} from '@tpr/shared/types';

/**
 * A subscription joined with the catalog item it points at, so the list can
 * render a name, type and scope rather than a bare UUID.
 */
export interface SubscriptionRow {
  subscription: Subscription;
  /** `null` when the item is no longer visible to the user (deleted / RLS). */
  item: TprItem | null;
  /** Display label — the item's display name, falling back to its id. */
  label: string;
  /** Scope the item is defined at; unresolved rows are bucketed under USER. */
  scope: ScopeType;
}

/** One scope bucket in the grouped view. */
export interface SubscriptionGroup {
  scope: ScopeType;
  rows: SubscriptionRow[];
}

/**
 * Lists the current user's subscription records (`GET /api/v1/subscriptions`),
 * grouped by the scope of the item each one targets.
 *
 * The backend's subscription payload carries only `{id, itemId, optedIn}`, so
 * this page joins it against `GET /api/v1/items` client-side to recover the
 * name, type and scope needed for a meaningful list. A subscription whose item
 * cannot be resolved still renders (under USER) with its raw id, rather than
 * silently disappearing.
 *
 * Each row offers the inverse action inline: opted-in rows can be opted out,
 * opted-out rows can be removed entirely (reverting to the enforcement
 * default). Rows are mutated in place on success so the list never re-flashes.
 */
@Component({
  selector: 'app-subscriptions',
  standalone: true,
  imports: [CommonModule, RouterModule],
  templateUrl: './subscriptions.component.html',
  styleUrl: './subscriptions.component.scss',
})
export class SubscriptionsComponent {
  private readonly subscriptionService = inject(SubscriptionService);
  private readonly itemService = inject(ItemService);

  readonly rows = signal<SubscriptionRow[]>([]);
  readonly loading = signal(false);
  readonly loadError = signal<string | null>(null);

  /** Item id currently being mutated, so only that row shows a busy state. */
  readonly pendingItemId = signal<string | null>(null);
  readonly actionError = signal<string | null>(null);

  /** Rows bucketed by scope, in TENANT → PROJECT → USER order. Empty buckets are dropped. */
  readonly groups = computed<SubscriptionGroup[]>(() => {
    const rows = this.rows();
    return SCOPE_TYPES.map((scope) => ({
      scope,
      rows: rows.filter((r) => r.scope === scope),
    })).filter((group) => group.rows.length > 0);
  });

  /** True once loading finished with no error and nothing to show. */
  readonly empty = computed(
    () => !this.loading() && !this.loadError() && this.rows().length === 0,
  );

  constructor() {
    this.reload();
  }

  /** (Re)loads subscriptions and items together and rebuilds the joined rows. */
  reload(): void {
    this.loading.set(true);
    this.loadError.set(null);
    this.actionError.set(null);
    forkJoin({
      subscriptions: this.subscriptionService.list(),
      items: this.itemService.list(),
    }).subscribe({
      next: ({ subscriptions, items }) => {
        this.rows.set(this.join(subscriptions, items));
        this.loading.set(false);
      },
      error: (err) => {
        this.rows.set([]);
        this.loading.set(false);
        this.loadError.set(toApiError(err).message);
      },
    });
  }

  private join(
    subscriptions: readonly Subscription[],
    items: readonly TprItem[],
  ): SubscriptionRow[] {
    const byId = new Map(items.map((i) => [i.id, i]));
    return subscriptions.map((subscription) => {
      const item = byId.get(subscription.itemId) ?? null;
      return {
        subscription,
        item,
        label: item?.displayName || item?.name || subscription.itemId,
        scope: item?.scopeType ?? 'USER',
      };
    });
  }

  /** Whether a given row is mid-request. */
  isPending(row: SubscriptionRow): boolean {
    return this.pendingItemId() === row.subscription.itemId;
  }

  /** Flips an opted-in subscription to opted-out (`PUT .../subscription`). */
  optOut(row: SubscriptionRow): void {
    if (this.pendingItemId()) {
      return;
    }
    const itemId = row.subscription.itemId;
    this.pendingItemId.set(itemId);
    this.actionError.set(null);
    this.subscriptionService.optOut(itemId).subscribe({
      next: (updated) => {
        this.replaceRow(itemId, updated);
        this.pendingItemId.set(null);
      },
      error: (err) => {
        this.pendingItemId.set(null);
        this.actionError.set(toApiError(err).message);
      },
    });
  }

  /**
   * Drops the subscription record entirely (`DELETE .../subscription`), so the
   * item reverts to its enforcement default. The row leaves the list.
   */
  remove(row: SubscriptionRow): void {
    if (this.pendingItemId()) {
      return;
    }
    const itemId = row.subscription.itemId;
    this.pendingItemId.set(itemId);
    this.actionError.set(null);
    this.subscriptionService.remove(itemId).subscribe({
      next: () => {
        this.rows.update((rows) =>
          rows.filter((r) => r.subscription.itemId !== itemId),
        );
        this.pendingItemId.set(null);
      },
      error: (err) => {
        this.pendingItemId.set(null);
        this.actionError.set(toApiError(err).message);
      },
    });
  }

  private replaceRow(itemId: string, subscription: Subscription): void {
    this.rows.update((rows) =>
      rows.map((r) =>
        r.subscription.itemId === itemId ? { ...r, subscription } : r,
      ),
    );
  }

  /** `trackBy` for the row list. */
  trackRow(_index: number, row: SubscriptionRow): string {
    return row.subscription.id;
  }
}
