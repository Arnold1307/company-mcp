import { Component, EventEmitter, Output, inject, signal } from '@angular/core';
import { CommonModule } from '@angular/common';
import { ActivatedRoute, RouterModule } from '@angular/router';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { ITEM_TYPES, ItemType } from '@tpr/shared/types';

/** A primary navigation entry rendered in the sidebar. */
interface NavItem {
  label: string;
  path: string;
  /** Decorative glyph shown before the label. */
  icon: string;
  /** Match the route exactly (used for the dashboard root). */
  exact?: boolean;
}

/** Human-readable labels for the catalog item types. */
const TYPE_LABELS: Record<ItemType, string> = {
  TOOL: 'Tools',
  PROMPT: 'Prompts',
  RESOURCE: 'Resources',
};

/**
 * Collapsible left navigation for the dashboard layout.
 *
 * Contains two groups:
 *  - **Primary navigation** — Dashboard, Skills/Items, Subscriptions, Projects,
 *    Settings.
 *    Active-route highlighting is provided by `routerLinkActive`.
 *  - **Type filters** — Tools / Prompts / Resources. These are links into the
 *    item browser (`/admin/items?type=…`); the active one is derived from the
 *    current `type` query parameter so the highlight stays in sync no matter how
 *    the filter was set.
 *
 * Every navigation click emits {@link navigate} so the host layout can close the
 * off-canvas drawer on mobile.
 */
@Component({
  selector: 'app-sidebar',
  standalone: true,
  imports: [CommonModule, RouterModule],
  templateUrl: './sidebar.component.html',
  styleUrl: './sidebar.component.scss',
})
export class SidebarComponent {
  private readonly route = inject(ActivatedRoute);

  /** Emitted whenever the user activates any navigation link. */
  @Output() readonly navigate = new EventEmitter<void>();

  /** The item-browser route the type filters point at. */
  readonly browsePath = '/admin/items';

  readonly navItems: readonly NavItem[] = [
    { label: 'Dashboard', path: '/admin/dashboard', icon: '▤', exact: false },
    { label: 'Skills & Items', path: '/admin/items', icon: '◆' },
    { label: 'Subscriptions', path: '/admin/subscriptions', icon: '★' },
    { label: 'Projects', path: '/admin/projects', icon: '▦' },
    { label: 'Settings', path: '/admin/settings', icon: '⚙' },
  ];

  readonly typeFilters: readonly { type: ItemType; label: string }[] =
    ITEM_TYPES.map((type) => ({ type, label: TYPE_LABELS[type] }));

  /** The item type currently selected via the `type` query parameter, if any. */
  readonly activeType = signal<ItemType | null>(null);

  constructor() {
    this.route.queryParamMap.pipe(takeUntilDestroyed()).subscribe((params) => {
      const type = params.get('type');
      this.activeType.set(this.isItemType(type) ? type : null);
    });
  }

  onNavigate(): void {
    this.navigate.emit();
  }

  private isItemType(value: string | null): value is ItemType {
    return value === 'TOOL' || value === 'PROMPT' || value === 'RESOURCE';
  }
}
