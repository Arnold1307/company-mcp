import { Injectable, inject, signal } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { BehaviorSubject, Observable, of } from 'rxjs';
import { catchError, map, tap } from 'rxjs/operators';
import { AUTH_CONFIG } from '../auth.config';
import { UserProfile } from '@tpr/shared/types';

/** Authentication mechanism the user selected on the login page. */
export type AuthMethod = 'oauth2' | 'pat';

/**
 * Central authentication state holder for the admin portal.
 *
 * Two authentication modes are supported:
 *
 *  - **OAuth2 / OIDC (Entra ID)** — the browser is redirected to the backend's
 *    `/oauth2/authorization/entra-id` endpoint; after the Entra round-trip the
 *    backend establishes a session cookie (httpOnly, set by Spring Security).
 *    No token is ever visible to JavaScript; requests carry the cookie via
 *    `withCredentials`.
 *  - **Personal Access Token (PAT)** — the user pastes a `ccr_…` token which is
 *    stored in `localStorage` and attached as a `Bearer` header by the auth
 *    interceptor. This is less secure than the cookie session (XSS-readable),
 *    which the login UI warns about.
 *
 * `isAuthenticated$()` reflects the best local knowledge; `checkSession()`
 * confirms it against the backend (`/api/v1/auth/me`).
 */
@Injectable({ providedIn: 'root' })
export class AuthService {
  private readonly http = inject(HttpClient);
  private readonly config = inject(AUTH_CONFIG);

  private readonly authenticatedSubject = new BehaviorSubject<boolean>(this.hasPatToken());

  /** The currently authenticated user profile, or `null` when not authenticated. */
  readonly currentUser = signal<UserProfile | null>(null);

  /** Emits the current authentication state and every subsequent change. */
  isAuthenticated$(): Observable<boolean> {
    return this.authenticatedSubject.asObservable();
  }

  /** Synchronous snapshot of the authentication state. */
  isAuthenticated(): boolean {
    return this.authenticatedSubject.value;
  }

  /** Returns the stored PAT, or `null` for OAuth2 (cookie) sessions. */
  getToken(): string | null {
    return localStorage.getItem(this.config.patStorageKey);
  }

  /** Persists a PAT and marks the session as (optimistically) authenticated. */
  setToken(token: string): void {
    localStorage.setItem(this.config.patStorageKey, token);
    this.authenticatedSubject.next(true);
  }

  /** Redirects the browser into the backend-driven OAuth2 / OIDC login flow. */
  loginWithOAuth2(): void {
    this.redirectTo(this.config.backendUrl + this.config.authorizeUrl);
  }

  /**
   * Performs the browser navigation. Kept in one place so tests can intercept it;
   * jsdom does not allow replacing `window.location`.
   */
  protected redirectTo(url: string): void {
    window.location.href = url;
  }

  /**
   * Detects an active session by calling the backend `me` endpoint. Works for
   * both auth modes: the interceptor attaches the PAT header or the browser
   * sends the session cookie. Updates {@link isAuthenticated$} and
   * {@link currentUser} accordingly.
   */
  checkSession(): Observable<boolean> {
    return this.http
      .get<UserProfile>(this.config.backendUrl + this.config.authMeEndpoint, { withCredentials: true })
      .pipe(
        map((profile) => {
          this.currentUser.set(profile);
          this.authenticatedSubject.next(true);
          return true;
        }),
        catchError(() => {
          this.currentUser.set(null);
          this.authenticatedSubject.next(false);
          return of(false);
        }),
      );
  }

  /**
   * Terminates the session. Clears any local PAT and asks the backend to drop
   * the server-side OIDC session. Local state is cleared even if the backend
   * call fails, so the user is never stranded in a half-authenticated state.
   */
  logout(): Observable<void> {
    const clearLocal = () => {
      localStorage.removeItem(this.config.patStorageKey);
      this.currentUser.set(null);
      this.authenticatedSubject.next(false);
    };

    return this.http
      .post<void>(this.config.backendUrl + this.config.logoutEndpoint, {}, { withCredentials: true })
      .pipe(
        tap(() => clearLocal()),
        map(() => void 0),
        catchError(() => {
          clearLocal();
          return of(void 0);
        }),
      );
  }

  private hasPatToken(): boolean {
    return !!localStorage.getItem(this.config.patStorageKey);
  }
}
