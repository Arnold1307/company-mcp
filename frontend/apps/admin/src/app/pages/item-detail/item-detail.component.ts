import { Component, computed, inject, signal } from '@angular/core';
import { CommonModule } from '@angular/common';
import { ActivatedRoute, Router, RouterModule } from '@angular/router';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import {
  ItemService,
  SubscriptionService,
  VersionService,
  toApiError,
} from '@tpr/shared/api';
import { AuthService } from '@tpr/shared/auth';
import {
  Subscription,
  SubscriptionState,
  TprItem,
  TprItemVersion,
  findPublished,
  isEffectivelyActive,
  isSubscriptionToggleable,
  subscriptionState,
} from '@tpr/shared/types';

/**
 * Read-only view of a single catalog item (`GET /api/v1/items/{id}`) with Edit
 * and Delete actions, its version history, and a subscription panel.
 *
 * Three independent loads run per route id, each with its own error channel so
 * a failing sub-resource never blanks the page:
 *  - the item metadata (`/items/{id}`),
 *  - its versions (`/items/{id}/versions`) — the `PUBLISHED` one is shown
 *    expanded, the rest listed as history with lifecycle badges,
 *  - the user's subscription record (derived from `/subscriptions`).
 *
 * Delete is a two-step interaction: the first click reveals an inline
 * confirmation, the second performs `DELETE /items/{id}`. Server errors are
 * surfaced in-place — 403 when the principal lacks the admin/editor role, and
 * 409 when the backend refuses the delete (a PFLICHT item or one with active
 * subscriptions).
 *
 * The subscription toggle honours the item's enforcement level: `PFLICHT` items
 * render a "Mandatory" badge with no control at all, `STANDARD` items offer
 * opt-out (and re-opt-in), `OPTIONAL` items offer opt-in (and opt-out again).
 */
@Component({
  selector: 'app-item-detail',
  standalone: true,
  imports: [CommonModule, RouterModule],
  templateUrl: './item-detail.component.html',
  styleUrl: './item-detail.component.scss',
})
export class ItemDetailComponent {
  private readonly itemService = inject(ItemService);
  private readonly versionService = inject(VersionService);
  private readonly subscriptionService = inject(SubscriptionService);
  private readonly authService = inject(AuthService);
  private readonly route = inject(ActivatedRoute);
  private readonly router = inject(Router);

  readonly item = signal<TprItem | null>(null);
  readonly loading = signal(false);
  readonly loadError = signal<string | null>(null);

  /** Whether the inline "are you sure?" delete confirmation is showing. */
  readonly confirmingDelete = signal(false);
  readonly deleting = signal(false);
  /** Error surfaced from a failed delete (403 / 409 / network). */
  readonly deleteError = signal<string | null>(null);

  // --- Versions ------------------------------------------------------------

  readonly versions = signal<TprItemVersion[]>([]);
  readonly versionsLoading = signal(false);
  readonly versionsError = signal<string | null>(null);

  /** The single `PUBLISHED` version, whose content is rendered in full. */
  readonly publishedVersion = computed(() => findPublished(this.versions()));

  /** Every version other than the published one, for the history list. */
  readonly versionHistory = computed(() => {
    const published = this.publishedVersion();
    return this.versions().filter((v) => v.id !== published?.id);
  });

  // --- Subscription --------------------------------------------------------

  readonly subscription = signal<Subscription | null>(null);
  readonly subscriptionLoading = signal(false);
  readonly subscriptionSaving = signal(false);
  readonly subscriptionError = signal<string | null>(null);

  /** `OPTED_IN` / `OPTED_OUT` / `NONE` for the current item. */
  readonly subscriptionState = computed<SubscriptionState>(() =>
    subscriptionState(this.subscription()),
  );

  /** Whether the item is in the user's effective set right now. */
  readonly effectivelyActive = computed(() =>
    isEffectivelyActive(this.subscription()),
  );

  /** Whether the user may change their subscription for this item. */
  readonly canToggleSubscription = computed(() => isSubscriptionToggleable());

  /** Label for the toggle button, derived from the current effective state. */
  readonly toggleLabel = computed(() =>
    this.effectivelyActive() ? 'Opt out' : 'Opt in',
  );

  /**
   * Whether the current user may edit or delete this item.
   * Only USER-scoped items owned by the authenticated user are editable.
   */
  readonly canEdit = computed(() => {
    const item = this.item();
    const userId = this.authService.currentUser()?.userId;
    return item?.scopeType === 'USER' && item?.scopeId === userId;
  });

  constructor() {
    this.route.paramMap.pipe(takeUntilDestroyed()).subscribe((params) => {
      const id = params.get('id');
      if (id) {
        this.load(id);
        this.loadVersions(id);
        this.loadSubscription(id);
      }
    });
  }

  private load(id: string): void {
    this.loading.set(true);
    this.loadError.set(null);
    this.confirmingDelete.set(false);
    this.deleteError.set(null);
    this.itemService.getById(id).subscribe({
      next: (item) => {
        this.item.set(item);
        this.loading.set(false);
      },
      error: (err) => {
        this.item.set(null);
        this.loading.set(false);
        this.loadError.set(toApiError(err).message);
      },
    });
  }

  private loadVersions(id: string): void {
    this.versionsLoading.set(true);
    this.versionsError.set(null);
    this.versionService.list(id).subscribe({
      next: (versions) => {
        this.versions.set(versions);
        this.versionsLoading.set(false);
      },
      error: (err) => {
        this.versions.set([]);
        this.versionsLoading.set(false);
        this.versionsError.set(toApiError(err).message);
      },
    });
  }

  private loadSubscription(id: string): void {
    this.subscriptionLoading.set(true);
    this.subscriptionError.set(null);
    this.subscriptionService.getForItem(id).subscribe({
      next: (sub) => {
        this.subscription.set(sub);
        this.subscriptionLoading.set(false);
      },
      error: (err) => {
        this.subscription.set(null);
        this.subscriptionLoading.set(false);
        this.subscriptionError.set(toApiError(err).message);
      },
    });
  }

  /**
   * Flips the user's subscription for this item. No-ops for PFLICHT items and
   * while a save is already in flight.
   */
  toggleSubscription(): void {
    const item = this.item();
    if (!item || !this.canToggleSubscription() || this.subscriptionSaving()) {
      return;
    }
    const optedIn = !this.effectivelyActive();
    this.subscriptionSaving.set(true);
    this.subscriptionError.set(null);
    this.subscriptionService.set(item.id, optedIn).subscribe({
      next: (sub) => {
        this.subscription.set(sub);
        this.subscriptionSaving.set(false);
      },
      error: (err) => {
        this.subscriptionSaving.set(false);
        this.subscriptionError.set(toApiError(err).message);
      },
    });
  }

  /** Drops the explicit record, reverting the item to its enforcement default. */
  resetSubscription(): void {
    const item = this.item();
    if (!item || !this.subscription() || this.subscriptionSaving()) {
      return;
    }
    this.subscriptionSaving.set(true);
    this.subscriptionError.set(null);
    this.subscriptionService.remove(item.id).subscribe({
      next: () => {
        this.subscription.set(null);
        this.subscriptionSaving.set(false);
      },
      error: (err) => {
        this.subscriptionSaving.set(false);
        this.subscriptionError.set(toApiError(err).message);
      },
    });
  }

  edit(): void {
    const item = this.item();
    if (item) {
      this.router.navigate(['/admin/items', item.id, 'edit']);
    }
  }

  askDelete(): void {
    this.deleteError.set(null);
    this.confirmingDelete.set(true);
  }

  cancelDelete(): void {
    this.confirmingDelete.set(false);
  }

  confirmDelete(): void {
    const item = this.item();
    if (!item) {
      return;
    }
    this.deleting.set(true);
    this.deleteError.set(null);
    this.itemService.delete(item.id).subscribe({
      next: () => {
        this.deleting.set(false);
        this.confirmingDelete.set(false);
        this.router.navigate(['/admin/items']);
      },
      error: (err) => {
        this.deleting.set(false);
        this.deleteError.set(toApiError(err).message);
      },
    });
  }
}
