import { Component, EventEmitter, Output, computed, inject, signal } from '@angular/core';
import { CommonModule } from '@angular/common';
import { ActivatedRoute, RouterModule } from '@angular/router';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { ITEM_TYPES, ItemType, SCOPE_TYPES, ScopeType } from '@tpr/shared/types';
import { AuthService } from '@tpr/shared/auth';

interface NavItem {
  label: string;
  path: string;
  icon: string;
  exact?: boolean;
}

const TYPE_LABELS: Record<ItemType, string> = {
  TOOL: 'Tools',
  PROMPT: 'Prompts',
  RESOURCE: 'Resources',
};

const SCOPE_LABELS: Record<ScopeType, string> = {
  TENANT: 'Company',
  PROJECT: 'Groups',
  USER: 'User',
};

/**
 * Collapsible left navigation for the dashboard layout.
 *
 * Contains three groups:
 *  - **Primary navigation** — Dashboard, MCP, Subscriptions, Tokens, Projects.
 *  - **Type filters** — Tools / Prompts / Resources.
 *  - **Scope filters** — Company / Groups / User.
 *
 * Every navigation click emits {@link navigate} so the host layout can close
 * the off-canvas drawer on mobile.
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
  private readonly authService = inject(AuthService);

  @Output() readonly navigate = new EventEmitter<void>();

  readonly browsePath = '/admin/items';

  private readonly baseNavItems: readonly NavItem[] = [
    { label: 'Dashboard', path: '/admin/dashboard', icon: '▤', exact: false },
    { label: 'MCP', path: '/admin/items', icon: '◆' },
    { label: 'Subscriptions', path: '/admin/subscriptions', icon: '★' },
    { label: 'Tokens', path: '/admin/tokens', icon: '🔑' },
    { label: 'Projects', path: '/admin/projects', icon: '▦' },
    { label: 'Governance', path: '/admin/governance', icon: '⚖' },
    { label: 'Nachweise', path: '/admin/evidence', icon: '✔' },
  ];

  readonly navItems = computed<readonly NavItem[]>(() => this.authService.currentUser()?.role === 'ADMIN'
    ? [...this.baseNavItems, { label: 'Members', path: '/admin/members', icon: '♙' }]
    : this.baseNavItems);

  readonly adminNavItems = computed<readonly NavItem[]>(() => this.authService.currentUser()?.role === 'ADMIN'
    ? [
        { label: 'Audit Log', path: '/admin/audit', icon: 'A' },
        { label: 'Service Tokens', path: '/admin/service-tokens', icon: '⚿' },
      ]
    : []);

  readonly skillHubItems = computed<readonly NavItem[]>(() => {
    const base: NavItem[] = [
      { label: 'Skill Catalog', path: '/admin/skills', icon: '✦' },
      { label: 'My Skills', path: '/admin/my-skills', icon: '✎' },
      { label: 'Discover Repos', path: '/admin/discover', icon: '⌖' },
      { label: 'Eval Lab', path: '/admin/evals', icon: '⚗' },
      { label: 'Rule Proposals', path: '/admin/proposals', icon: '⚡' },
      { label: 'Submissions', path: '/admin/submissions', icon: '⇄' },
      { label: 'Installations', path: '/admin/installations', icon: '⚙' },
      { label: 'Notifications', path: '/admin/notifications', icon: '🔔' },
    ];
    if (this.authService.currentUser()?.role === 'ADMIN') {
      base.push({ label: 'AI & Audit Ops', path: '/admin/ai-governance', icon: '🛡' });
    }
    return base;
  });

  readonly typeFilters: readonly { type: ItemType; label: string }[] =
    ITEM_TYPES.map((type) => ({ type, label: TYPE_LABELS[type] }));

  readonly scopeFilters: readonly { scope: ScopeType; label: string }[] =
    SCOPE_TYPES.map((scope) => ({ scope, label: SCOPE_LABELS[scope] }));

  readonly activeType = signal<ItemType | null>(null);
  readonly activeScope = signal<ScopeType | null>(null);

  constructor() {
    this.route.queryParamMap.pipe(takeUntilDestroyed()).subscribe((params) => {
      const type = params.get('type');
      const scope = params.get('scope');
      this.activeType.set(this.isItemType(type) ? type : null);
      this.activeScope.set(this.isScopeType(scope) ? scope : null);
    });
  }

  onNavigate(): void {
    this.navigate.emit();
  }

  private isItemType(value: string | null): value is ItemType {
    return value === 'TOOL' || value === 'PROMPT' || value === 'RESOURCE';
  }

  private isScopeType(value: string | null): value is ScopeType {
    return value === 'TENANT' || value === 'PROJECT' || value === 'USER';
  }
}
