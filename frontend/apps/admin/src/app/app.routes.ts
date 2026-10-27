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
  {\r
    path: 'login',\r
    loadComponent: () =>\r
      import('./pages/login/login.component').then((m) => m.LoginComponent),\r
  },\r
  {\r
    path: 'admin',\r
    canActivate: [authGuard],\r
    loadComponent: () =>\r
      import('./layouts/dashboard/dashboard-layout.component').then(\r
        (m) => m.DashboardLayoutComponent,\r
      ),\r
    children: [\r
      { path: '', redirectTo: 'dashboard', pathMatch: 'full' },\r
      {\r
        path: 'dashboard',\r
        loadComponent: () =>\r
          import('./pages/dashboard/dashboard.component').then(\r
            (m) => m.DashboardComponent,\r
          ),\r
      },\r
      {\r
        path: 'items',\r
        loadComponent: () =>\r
          import('./pages/items/items.component').then((m) => m.ItemsComponent),\r
      },\r
      {\r
        // Must precede `items/:id` so "new" is not captured as an item id.\r
        path: 'items/new',\r
        loadComponent: () =>\r
          import('./pages/item-form/item-form.component').then(\r
            (m) => m.ItemFormComponent,\r
          ),\r
        data: { mode: 'create' },\r
      },\r
      {\r
        path: 'items/:id/edit',\r
        loadComponent: () =>\r
          import('./pages/item-form/item-form.component').then(\r
            (m) => m.ItemFormComponent,\r
          ),\r
        data: { mode: 'edit' },\r
      },\r
      {\r
        path: 'items/:id',\r
        loadComponent: () =>\r
          import('./pages/item-detail/item-detail.component').then(\r
            (m) => m.ItemDetailComponent,\r
          ),\r
      },\r
      {\r
        path: 'subscriptions',\r
        loadComponent: () =>\r
          import('./pages/subscriptions/subscriptions.component').then(\r
            (m) => m.SubscriptionsComponent,\r
          ),\r
      },\r
      {\r
        path: 'tokens',\r
        loadComponent: () =>\r
          import('./pages/tokens/tokens.component').then(\r
            (m) => m.TokensComponent,\r
          ),\r
      },\r
      {\r
        path: 'projects',\r
        loadComponent: () =>\r
          import('./pages/projects/projects.component').then(\r
            (m) => m.ProjectsComponent,\r
          ),\r
      },\r
    ],\r
  },\r
  { path: '', redirectTo: 'admin', pathMatch: 'full' },\r
  { path: '**', redirectTo: 'admin' },\r
];\r
