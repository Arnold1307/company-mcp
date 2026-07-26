import { Component, inject, signal } from '@angular/core';
import { CommonModule } from '@angular/common';
import { ActivatedRoute, RouterModule } from '@angular/router';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { ItemService } from '@tpr/shared/api';
import { ITEM_TYPES, ItemType, TprItem } from '@tpr/shared/types';

/** Filter chip descriptor rendered above the item list. */
interface TypeChip {
  /** `null` = the "All" chip (no server-side type filter). */
  type: ItemType | null;
  label: string;
}

/**
 * The skill / item browser: lists the catalog items visible to the current
 * principal (`GET /api/v1/items`) and lets the user narrow them by type.
 *
 * The active type is taken from the `type` query parameter, so the sidebar type
 * filters, the inline chips here, and a bookmarked URL all stay in sync. Every
 * query-param change re-fetches from the backend (the server filters by type).
 *
 * The four canonical states are handled explicitly: loading, error (with retry),
 * empty, and the populated list. Rows link to `/admin/items/:id` — the detail
 * page arrives in a later task, so for now the target is a routable placeholder.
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
  private readonly route = inject(ActivatedRoute);

  readonly items = signal<TprItem[]>([]);
  readonly loading = signal(false);
  readonly error = signal<string | null>(null);
  readonly activeType = signal<ItemType | null>(null);

  readonly chips: readonly TypeChip[] = [
    { type: null, label: 'All' },
    ...ITEM_TYPES.map((type) => ({ type, label: this.labelFor(type) })),
  ];

  constructor() {
    this.route.queryParamMap.pipe(takeUntilDestroyed()).subscribe((params) => {
      const type = params.get('type');
      this.activeType.set(this.isItemType(type) ? type : null);
      this.load();
    });
  }

  /** Query parameters that select the given chip, for its `routerLink`. */
  queryParamsFor(type: ItemType | null): Record<string, string | null> {
    return { type };
  }

  retry(): void {
    this.load();
  }

  private load(): void {
    this.loading.set(true);
    this.error.set(null);
    const type = this.activeType() ?? undefined;
    this.itemService.list(type).subscribe({
      next: (items) => {
        this.items.set(items);
        this.loading.set(false);
      },
      error: () => {
        this.items.set([]);
        this.error.set('Could not load items. Please try again.');
        this.loading.set(false);
      },
    });
  }

  private labelFor(type: ItemType): string {
    return type.charAt(0) + type.slice(1).toLowerCase();
  }

  private isItemType(value: string | null): value is ItemType {
    return value === 'TOOL' || value === 'PROMPT' || value === 'RESOURCE';
  }
}
