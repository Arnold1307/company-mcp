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
    ],
  },
  { path: '', redirectTo: 'admin', pathMatch: 'full' },
  { path: '**', redirectTo: 'admin' },
];
