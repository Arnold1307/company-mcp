import { Component, inject, signal } from '@angular/core';
import { CommonModule } from '@angular/common';
import { ActivatedRoute, RouterModule } from '@angular/router';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { ItemService } from '@tpr/shared/api';
import { ITEM_TYPES, ItemType, ScopeType, TprItem, canUserEditItem } from '@tpr/shared/types';
import { AuthService } from '@tpr/shared/auth';

interface TypeChip {
  type: ItemType | null;
  label: string;
}

interface ScopeChip {
  scope: ScopeType | null;
  label: string;
}

/**
 * The MCP browser: lists catalog items visible to the current principal and
 * lets the user narrow them by type and scope, with server-side pagination.
 *
 * Active type and scope are driven by query parameters (`type`, `scope`,
 * `projectSlug`), so the sidebar filters, inline chips, and bookmarked URLs
 * all stay in sync. Every query-param change re-fetches from the backend.
 *
 * Edit links are shown only for items the current user has permission to edit
 * (matching backend RBAC: Tenant Admin, Project Editor/Admin, or User-scope Owner).
 */
@Component({
  selector: 'app-skill-browser',
  standalone: true,
  imports: [CommonModule, RouterModule],
  templateUrl: './skill-browser.component.html',
  styleUrl: './skill-browser.component.scss',
})
export class SkillBrowserComponent {
  private readonly itemService = inject(ItemService);
  private readonly authService = inject(AuthService);
  private readonly route = inject(ActivatedRoute);

  readonly items = signal<TprItem[]>([]);
  readonly loading = signal(false);
  readonly error = signal<string | null>(null);
  readonly activeType = signal<ItemType | null>(null);
  readonly activeScope = signal<ScopeType | null>(null);
  readonly activeProjectSlug = signal<string | null>(null);

  readonly page = signal(0);
  readonly size = signal(12);
  readonly totalCount = signal(0);
  readonly totalPages = signal(1);

  readonly typeChips: readonly TypeChip[] = [
    { type: null, label: 'All' },
    ...ITEM_TYPES.map((type) => ({ type, label: this.labelFor(type) })),
  ];

  readonly scopeChips: readonly ScopeChip[] = [
    { scope: null, label: 'All Scopes' },
    { scope: 'TENANT', label: 'Company' },
    { scope: 'PROJECT', label: 'Groups' },
    { scope: 'USER', label: 'User' },
  ];

  constructor() {
    this.route.queryParamMap.pipe(takeUntilDestroyed()).subscribe((params) => {
      const type = params.get('type');
      const scope = params.get('scope');
      const projectSlug = params.get('projectSlug');
      this.activeType.set(this.isItemType(type) ? type : null);
      this.activeScope.set(this.isScopeType(scope) ? scope : null);
      this.activeProjectSlug.set(projectSlug);
      this.page.set(0);
      this.load();
    });
  }

  get currentUserId(): string | null {
    return this.authService.currentUser()?.userId ?? null;
  }

  isEditable(item: TprItem): boolean {
    return canUserEditItem(item, this.authService.currentUser());
  }

  queryParamsFor(type: ItemType | null): Record<string, string | null> {
    return { type };
  }

  scopeQueryParamsFor(scope: ScopeType | null): Record<string, string | null> {
    return { scope, projectSlug: null };
  }

  nextPage(): void {
    if (this.page() < this.totalPages() - 1) {
      this.page.update((p) => p + 1);
      this.load();
    }
  }

  prevPage(): void {
    if (this.page() > 0) {
      this.page.update((p) => p - 1);
      this.load();
    }
  }

  goToPage(newPage: number): void {
    if (newPage >= 0 && newPage < this.totalPages() && newPage !== this.page()) {
      this.page.set(newPage);
      this.load();
    }
  }

  retry(): void {
    this.load();
  }

  private load(): void {
    this.loading.set(true);
    this.error.set(null);
    const type = this.activeType() ?? undefined;
    const scope = this.activeScope() ?? undefined;
    const projectSlug = this.activeProjectSlug() ?? undefined;

    if (typeof this.itemService.listPaged === 'function') {
      this.itemService.listPaged(type, scope, projectSlug, this.page(), this.size()).subscribe({
        next: (res) => {
          this.items.set(res.items);
          this.totalCount.set(res.totalCount);
          this.totalPages.set(res.totalPages);
          this.loading.set(false);
        },
        error: () => {
          this.items.set([]);
          this.error.set('Could not load MCPs. Please try again.');
          this.loading.set(false);
        },
      });
    } else {
      this.itemService.list(type, scope, projectSlug).subscribe({
        next: (items) => {
          this.items.set(items);
          this.totalCount.set(items.length);
          this.totalPages.set(1);
          this.loading.set(false);
        },
        error: () => {
          this.items.set([]);
          this.error.set('Could not load MCPs. Please try again.');
          this.loading.set(false);
        },
      });
    }
  }

  private labelFor(type: ItemType): string {
    return type.charAt(0) + type.slice(1).toLowerCase();
  }

  private isItemType(value: string | null): value is ItemType {
    return value === 'TOOL' || value === 'PROMPT' || value === 'RESOURCE';
  }

  private isScopeType(value: string | null): value is ScopeType {
    return value === 'TENANT' || value === 'PROJECT' || value === 'USER';
  }
}
