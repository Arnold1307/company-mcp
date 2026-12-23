import { inject } from '@angular/core';
import { CanActivateFn, Router, UrlTree } from '@angular/router';
import { Observable, of } from 'rxjs';
import { map } from 'rxjs/operators';
import { AuthService } from '../services/auth.service';

/**
 * Route guard protecting the admin area.
 *
 * If the {@link AuthService} already holds the user's profile the navigation
 * proceeds immediately. Otherwise it confirms with the backend
 * (`checkSession()`) — this is essential for OAuth2 sessions where, right after
 * the Entra redirect, the only evidence of authentication is the httpOnly
 * cookie which JavaScript cannot read, and after a page reload, where a stored
 * token survives but the name and role do not. On failure the user is redirected to
 * `/login`, preserving the attempted URL in a `returnUrl` query parameter.
 */
export const authGuard: CanActivateFn = (route, state): Observable<boolean | UrlTree> => {
  const auth = inject(AuthService);
  const router = inject(Router);

  const redirect = () =>
    router.createUrlTree(['/login'], { queryParams: { returnUrl: state.url } });

  if (auth.isAuthenticated() && auth.currentUser()) {
    return of(true);
  }

  return auth.checkSession().pipe(map((ok) => (ok ? true : redirect())));
};
