import { InjectionToken } from '@angular/core';

/**
 * Runtime configuration for the shared auth library.
 *
 * The library is app-agnostic, so it must not import an app's `environment.ts`
 * directly. Instead the hosting application provides a concrete {@link AuthConfig}
 * via the {@link AUTH_CONFIG} injection token (see `app.config.ts`).
 */
export interface AuthConfig {
  /** Absolute base URL of the Spring Boot backend (empty string ⇒ same origin). */
  backendUrl: string;
  /**
   * Backend endpoint that starts the OAuth2 / OIDC authorization-code flow.
   * Spring Security exposes this at `/oauth2/authorization/{registrationId}`.
   */
  authorizeUrl: string;
  /** Endpoint returning the currently authenticated identity (used for session detection). */
  authMeEndpoint: string;
  /** Endpoint that terminates the server-side OIDC session. */
  logoutEndpoint: string;
  /** localStorage key under which a Personal Access Token (PAT) is persisted. */
  patStorageKey: string;
}

export const DEFAULT_AUTH_CONFIG: AuthConfig = {
  backendUrl: '',
  authorizeUrl: '/oauth2/authorization/entra-id',
  authMeEndpoint: '/api/v1/auth/me',
  logoutEndpoint: '/api/v1/auth/logout',
  patStorageKey: 'tpr_pat_token',
};

export const AUTH_CONFIG = new InjectionToken<AuthConfig>('AUTH_CONFIG', {
  providedIn: 'root',
  factory: () => DEFAULT_AUTH_CONFIG,
});
