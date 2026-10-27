import { Component, computed, inject, signal } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { ActivatedRoute, Router, RouterModule } from '@angular/router';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { forkJoin } from 'rxjs';
import {
  AuditService,
  ItemService,
  ProjectService,
  SubscriptionService,
  VersionService,
  toApiError,
} from '@tpr/shared/api';
import { AuthService } from '@tpr/shared/auth';
import {
  CONTENT_TYPES,
  ContentType,
  DiffLine,
  Subscription,
  AuditEvent,
  SubscriptionState,
  TprItem,
  TprItemVersion,
  ResolvedMcpItem,
  canUserEditItem,
  computeLineDiff,
  findPublished,
  isEffectivelyActive,
  isSubscriptionToggleable,
  subscriptionState,
} from '@tpr/shared/types';

export interface PublishImpactSummary {
  action: 'NEW' | 'UPDATE' | 'SHADOWED';
  previousVersion?: string;
  newVersion: string;
  itemName: string;
  scopeType: string;
  currentCount: number;
  simulatedCount: number;
}

/**
 * Read-only view of a single catalog item (`GET /api/v1/items/{id}`) with Edit,
 * Delete, and 1-Click Export Bundle actions, version history inspection, diff comparison,
 * publish preview modal with Ist/Soll catalog resolution, and interactive version lifecycle
 * management (Create Draft, Publish, Deprecate, Archive) for authorized editors.
 */
@Component({
  selector: 'app-item-detail',
  standalone: true,
  imports: [CommonModule, FormsModule, RouterModule],
  templateUrl: './item-detail.component.html',
  styleUrl: './item-detail.component.scss',
})
export class ItemDetailComponent {
  private readonly itemService = inject(ItemService);
  private readonly versionService = inject(VersionService);
  private readonly subscriptionService = inject(SubscriptionService);
  private readonly auditService = inject(AuditService);
  private readonly projectService = inject(ProjectService);
  private readonly authService = inject(AuthService);
  private readonly route = inject(ActivatedRoute);
  private readonly router = inject(Router);

  readonly contentTypes = CONTENT_TYPES;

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

  // --- Version creation & lifecycle studio ---------------------------------

  readonly showNewVersionForm = signal(false);
  readonly newVersionNumber = signal('');
  readonly newVersionContentType = signal<ContentType>('PROMPT_TEMPLATE');
  readonly newVersionContent = signal('');
  readonly versionActionLoading = signal(false);
  readonly versionActionError = signal<string | null>(null);

  /** The single `PUBLISHED` version. */
  readonly publishedVersion = computed(() => findPublished(this.versions()));

  /** ID of the currently selected/inspected version (null = default to published). */
  readonly selectedVersionId = signal<string | null>(null);

  /** Currently displayed version in detail view. */
  readonly displayedVersion = computed<TprItemVersion | null>(() => {
    const selectedId = this.selectedVersionId();
    if (!selectedId) {
      return this.publishedVersion() ?? this.versions()[0] ?? null;
    }
    return this.versions().find((v) => v.id === selectedId) ?? this.publishedVersion() ?? this.versions()[0] ?? null;
  });

  /** Every version other than the currently displayed one, for the history list. */
  readonly versionHistory = computed(() => {
    const displayed = this.displayedVersion();
    return this.versions().filter((v) => v.id !== displayed?.id);
  });

  // --- Publish Preview Modal -----------------------------------------------

  readonly showPublishPreviewModal = signal(false);
  readonly pendingPublishVersionId = signal<string | null>(null);
  readonly publishPreviewLoading = signal(false);
  readonly publishPreviewError = signal<string | null>(null);
  readonly currentEffectiveCatalog = signal<ResolvedMcpItem[]>([]);
  readonly simulatedEffectiveCatalog = signal<ResolvedMcpItem[]>([]);

  readonly pendingPublishVersion = computed<TprItemVersion | null>(() => {
    const id = this.pendingPublishVersionId();
    if (!id) return null;
    return this.versions().find((v) => v.id === id) ?? null;
  });

  readonly publishImpact = computed<PublishImpactSummary | null>(() => {
    const it = this.item();
    const targetVer = this.pendingPublishVersion();
    if (!it || !targetVer) return null;

    const current = this.currentEffectiveCatalog();
    const simulated = this.simulatedEffectiveCatalog();

    const currMatch = current.find((c) => c.itemId === it.id || c.name === it.name);
    const simMatch = simulated.find((s) => s.itemId === it.id || s.name === it.name);

    let action: 'NEW' | 'UPDATE' | 'SHADOWED' = 'NEW';
    if (!simMatch) {
      action = 'SHADOWED';
    } else if (currMatch) {
      action = 'UPDATE';
    } else {
      action = 'NEW';
    }

    return {
      action,
      previousVersion: currMatch?.versionNumber,
      newVersion: targetVer.versionNumber,
      itemName: it.displayName || it.name,
      scopeType: it.scopeType,
      currentCount: current.length,
      simulatedCount: simulated.length,
    };
  });

  // --- Diff & Comparison ---------------------------------------------------

  readonly compareMode = signal(false);
  readonly diffBaseId = signal<string | null>(null);
  readonly diffTargetId = signal<string | null>(null);

  readonly diffBaseVersion = computed<TprItemVersion | null>(() => {
    const baseId = this.diffBaseId();
    if (baseId) {
      const match = this.versions().find((v) => v.id === baseId);
      if (match) return match;
    }
    return this.publishedVersion() ?? this.versions()[0] ?? null;
  });

  readonly diffTargetVersion = computed<TprItemVersion | null>(() => {
    const targetId = this.diffTargetId();
    if (targetId) {
      const match = this.versions().find((v) => v.id === targetId);
      if (match) return match;
    }
    const base = this.diffBaseVersion();
    const other = this.versions().find((v) => v.id !== base?.id);
    return other ?? base;
  });

  readonly diffLines = computed<DiffLine[]>(() => {
    if (!this.compareMode()) return [];
    const base = this.diffBaseVersion();
    const target = this.diffTargetVersion();
    return computeLineDiff(base?.content ?? '', target?.content ?? '');
  });

  // --- Subscription --------------------------------------------------------

  readonly subscription = signal<Subscription | null>(null);
  readonly subscriptionLoading = signal(false);
  readonly subscriptionSaving = signal(false);
  readonly subscriptionError = signal<string | null>(null);

  readonly selectedTab = signal<'details' | 'history'>('details');
  readonly auditEvents = signal<AuditEvent[]>([]);
  readonly auditLoading = signal(false);
  readonly auditError = signal<string | null>(null);
  readonly canViewAudit = computed(() => this.authService.currentUser()?.role === 'ADMIN');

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
   * Applies RBAC: Tenant Admin, Project Editor/Admin, or User-scope Owner.
   */
  readonly canEdit = computed(() => {
    return canUserEditItem(this.item(), this.authService.currentUser());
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
    this.itemService.get(id).subscribe({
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
        const pub = findPublished(versions);
        if (pub) {
          this.diffBaseId.set(pub.id);
        }
        const nonPub = versions.find((v) => v.id !== pub?.id);
        if (nonPub) {
          this.diffTargetId.set(nonPub.id);
        }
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

  // --- Actions -------------------------------------------------------------

  inspectVersion(id: string | null): void {
    this.selectedVersionId.set(id);
  }

  showAuditHistory(): void {
    const it = this.item();
    if (!it || !this.canViewAudit()) return;
    this.selectedTab.set('history');
    this.auditLoading.set(true);
    this.auditError.set(null);
    this.auditService.list({ targetId: it.id }).subscribe({
      next: (events) => { this.auditEvents.set(events); this.auditLoading.set(false); },
      error: (err) => { this.auditError.set(toApiError(err).message); this.auditLoading.set(false); },
    });
  }

  showDetails(): void {
    this.selectedTab.set('details');
  }

  toggleCompareMode(): void {
    this.compareMode.update((v) => !v);
  }

  setDiffBase(id: string): void {
    this.diffBaseId.set(id);
  }

  setDiffTarget(id: string): void {
    this.diffTargetId.set(id);
  }

  openNewVersionForm(): void {
    const it = this.item();
    const defaultType: ContentType =
      it?.type === 'TOOL'
        ? 'TOOL_DEFINITION'
        : it?.type === 'RESOURCE'
          ? 'RESOURCE_TEXT'
          : 'PROMPT_TEMPLATE';
    const current = this.displayedVersion();
    this.newVersionNumber.set('');
    this.newVersionContentType.set(defaultType);
    this.newVersionContent.set(current?.content ?? '');
    this.versionActionError.set(null);
    this.showNewVersionForm.set(true);
  }

  cancelNewVersionForm(): void {
    this.showNewVersionForm.set(false);
    this.versionActionError.set(null);
  }

  createDraftVersion(): void {
    const it = this.item();
    const versionNumber = this.newVersionNumber().trim();
    const content = this.newVersionContent().trim();
    if (!it || !versionNumber || !content || this.versionActionLoading()) {
      this.versionActionError.set('Version number and content are required.');
      return;
    }

    this.versionActionLoading.set(true);
    this.versionActionError.set(null);
    this.versionService
      .create(it.id, {
        versionNumber,
        contentType: this.newVersionContentType(),
        content,
      })
      .subscribe({
        next: (created) => {
          this.versions.update((list) => [created, ...list]);
          this.selectedVersionId.set(created.id);
          this.showNewVersionForm.set(false);
          this.versionActionLoading.set(false);
        },
        error: (err) => {
          this.versionActionLoading.set(false);
          this.versionActionError.set(toApiError(err).message);
        },
      });
  }

  openPublishPreview(versionId: string): void {
    const it = this.item();
    if (!it) return;

    this.pendingPublishVersionId.set(versionId);
    this.showPublishPreviewModal.set(true);
    this.publishPreviewLoading.set(true);
    this.publishPreviewError.set(null);

    forkJoin({
      current: this.projectService.resolveEffectiveSet(),
      simulated: this.projectService.resolveEffectiveSet(null, versionId),
    }).subscribe({
      next: ({ current, simulated }) => {
        this.currentEffectiveCatalog.set(current);
        this.simulatedEffectiveCatalog.set(simulated);
        this.publishPreviewLoading.set(false);
      },
      error: (err) => {
        this.publishPreviewError.set(toApiError(err).message);
        this.publishPreviewLoading.set(false);
      },
    });
  }

  confirmPublish(): void {
    const versionId = this.pendingPublishVersionId();
    if (!versionId) return;
    this.closePublishPreview();
    this.transitionVersion(versionId, 'publish');
  }

  closePublishPreview(): void {
    this.showPublishPreviewModal.set(false);
    this.pendingPublishVersionId.set(null);
    this.publishPreviewError.set(null);
  }

  transitionVersion(
    versionId: string,
    action: 'publish' | 'deprecate' | 'archive',
  ): void {
    const it = this.item();
    if (!it || this.versionActionLoading()) return;

    this.versionActionLoading.set(true);
    this.versionActionError.set(null);
    this.versionService[action](it.id, versionId).subscribe({
      next: () => {
        this.versionActionLoading.set(false);
        this.loadVersions(it.id);
      },
      error: (err) => {
        this.versionActionLoading.set(false);
        this.versionActionError.set(toApiError(err).message);
      },
    });
  }

  exportBundle(): void {
    const it = this.item();
    if (!it) return;
    this.itemService.exportBundle(it.id).subscribe({
      next: (bundle) => {
        const blob = new Blob([JSON.stringify(bundle, null, 2)], { type: 'application/json' });
        const url = URL.createObjectURL(blob);
        const link = document.createElement('a');
        link.href = url;
        link.download = `mcp-${it.name}-bundle.json`;
        link.click();
        URL.revokeObjectURL(url);
      },
      error: (err) => this.loadError.set(toApiError(err).message),
    });
  }

  /**
   * Flips the user's subscription for this item. No-ops while a save is already in flight.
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

  /** Drops the explicit record, reverting the item to its default state. */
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