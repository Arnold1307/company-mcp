import { Route } from '@angular/router';
import { authGuard } from '@tpr/shared/auth';

/**
 * Application routes.
 *
 *  - `/login` — public sign-in page (OAuth2 / PAT / demo accounts).
 *  - `/admin` — the authenticated area, guarded by {@link authGuard}. It uses
 *    {@link DashboardLayoutComponent} as a persistent shell (navbar + sidebar)
 *    and lazy-loads each child page.
 *  - Anything else redirects into `/admin`, where the guard decides whether the
 *    user proceeds or is bounced to `/login` with a `returnUrl`.
 */
export const appRoutes: Route[] = [
  {
    path: 'login',
    loadComponent: () =>
      import('./pages/login/login.component').then((m) => m.LoginComponent),
  },
  {
    path: 'admin',
    canActivate: [authGuard],
    loadComponent: () =>
      import('./layouts/dashboard/dashboard-layout.component').then(
        (m) => m.DashboardLayoutComponent,
      ),
    children: [
      { path: '', redirectTo: 'dashboard', pathMatch: 'full' },
      {
        path: 'dashboard',
        loadComponent: () =>
          import('./pages/dashboard/dashboard.component').then(
            (m) => m.DashboardComponent,
          ),
      },
      {
        path: 'items',
        loadComponent: () =>
          import('./pages/items/items.component').then((m) => m.ItemsComponent),
      },
      {
        // Must precede `items/:id` so "new" is not captured as an item id.
        path: 'items/new',
        loadComponent: () =>
          import('./pages/item-form/item-form.component').then(
            (m) => m.ItemFormComponent,
          ),
        data: { mode: 'create' },
      },
      {
        path: 'items/:id/edit',
        loadComponent: () =>
          import('./pages/item-form/item-form.component').then(
            (m) => m.ItemFormComponent,
          ),
        data: { mode: 'edit' },
      },
      {
        path: 'items/:id',
        loadComponent: () =>
          import('./pages/item-detail/item-detail.component').then(
            (m) => m.ItemDetailComponent,
          ),
      },
      {
        path: 'subscriptions',
        loadComponent: () =>
          import('./pages/subscriptions/subscriptions.component').then(
            (m) => m.SubscriptionsComponent,
          ),
      },
      {
        path: 'tokens',
        loadComponent: () =>
          import('./pages/tokens/tokens.component').then(
            (m) => m.TokensComponent,
          ),
      },
      {
        path: 'service-tokens',
        loadComponent: () =>
          import('./pages/service-tokens/service-tokens.component').then(
            (m) => m.ServiceTokensComponent,
          ),
      },
      {
        path: 'governance',
        loadComponent: () =>
          import('./pages/governance/governance.component').then(
            (m) => m.GovernanceComponent,
          ),
      },
      {
        path: 'evidence',
        loadComponent: () =>
          import('./pages/evidence/evidence.component').then((m) => m.EvidenceComponent),
      },
      {
        path: 'projects',
        loadComponent: () =>
          import('./pages/projects/projects.component').then(
            (m) => m.ProjectsComponent,
          ),
      },
      {
        path: 'members',
        loadComponent: () =>
          import('./pages/members/members.component').then((m) => m.MembersComponent),
      },
      {
        path: 'audit',
        loadComponent: () =>
          import('./pages/audit/audit.component').then((m) => m.AuditComponent),
      },
      {
        path: 'skills',
        loadComponent: () =>
          import('./pages/skills-catalog/skills-catalog.component').then(
            (m) => m.SkillsCatalogComponent,
          ),
      },
      {
        path: 'skills/:name',
        loadComponent: () =>
          import('./pages/skill-detail/skill-detail.component').then(
            (m) => m.SkillDetailComponent,
          ),
      },
      {
        path: 'my-skills',
        loadComponent: () =>
          import('./pages/my-skills/my-skills.component').then(
            (m) => m.MySkillsComponent,
          ),
      },
      {
        path: 'discover',
        loadComponent: () =>
          import('./pages/discover/discover.component').then(
            (m) => m.DiscoverComponent,
          ),
      },
      {
        path: 'evals',
        loadComponent: () =>
          import('./pages/evals/evals.component').then((m) => m.EvalsComponent),
      },
      {
        path: 'proposals',
        loadComponent: () =>
          import('./pages/rule-proposals/rule-proposals.component').then(
            (m) => m.RuleProposalsComponent,
          ),
      },
      {
        path: 'submissions',
        loadComponent: () =>
          import('./pages/submissions/submissions.component').then(
            (m) => m.SubmissionsComponent,
          ),
      },
      {
        path: 'submissions/:id',
        loadComponent: () =>
          import('./pages/submissions/submissions.component').then(
            (m) => m.SubmissionsComponent,
          ),
      },
      {
        path: 'installations',
        loadComponent: () =>
          import('./pages/installations/installations.component').then(
            (m) => m.InstallationsComponent,
          ),
      },
      {
        path: 'notifications',
        loadComponent: () =>
          import('./pages/notifications/notifications.component').then(
            (m) => m.NotificationsComponent,
          ),
      },
      {
        path: 'ai-governance',
        loadComponent: () =>
          import('./pages/ai-governance-admin/ai-governance-admin.component').then(
            (m) => m.AiGovernanceAdminComponent,
          ),
      },
    ],
  },
  { path: '', redirectTo: 'admin', pathMatch: 'full' },
  { path: '**', redirectTo: 'admin' },
];
