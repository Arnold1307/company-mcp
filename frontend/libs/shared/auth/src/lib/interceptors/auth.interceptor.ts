import { inject } from '@angular/core';
import { HttpInterceptorFn } from '@angular/common/http';
import { AuthService } from '../services/auth.service';

/**
 * Path prefixes for endpoints that drive the interactive OAuth2 / OIDC login
 * flow. These must never carry a (possibly stale) `Authorization` header — the
 * browser follows redirects to Entra ID where a bearer token is meaningless and
 * could interfere with the flow.
 */
const AUTH_FLOW_PREFIXES = ['/oauth2/', '/login/'];

/**
 * Matches on the URL path only, so both same-origin ("/oauth2/…") and absolute
 * ("https://host/oauth2/…") URLs work, while API paths that merely contain the
 * segment (e.g. "/api/v1/items/oauth2/…") still get the bearer header.
 */
function isAuthFlowEndpoint(url: string): boolean {
  const path = new URL(url, 'http://localhost').pathname;
  return AUTH_FLOW_PREFIXES.some((prefix) => path.startsWith(prefix));
}

/**
 * Attaches authentication to outgoing requests:
 *
 *  - Adds `Authorization: Bearer <pat>` when a Personal Access Token is stored.
 *  - Always sets `withCredentials` so the OAuth2 session cookie is sent for
 *    cross-origin backend calls.
 *  - Skips the OAuth2 / OIDC login-flow endpoints entirely.
 */
export const authInterceptor: HttpInterceptorFn = (req, next) => {
  if (isAuthFlowEndpoint(req.url)) {
    return next(req);
  }

  const auth = inject(AuthService);
  const token = auth.getToken();
  let authorized = req.clone({ withCredentials: true });

  if (token) {
    authorized = authorized.clone({
      setHeaders: { Authorization: `Bearer ${token}` },
    });
  }

  return next(authorized);
};
