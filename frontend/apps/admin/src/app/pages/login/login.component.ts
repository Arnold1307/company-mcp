import { Component, OnInit, inject, signal } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { ActivatedRoute, Router } from '@angular/router';
import { AuthMethod, AuthService } from '@tpr/shared/auth';
import { DemoAccount, environment } from '../../../environments/environment';
import { PageHelpButtonComponent } from '../../layouts/dashboard/page-help-button.component';

/**
 * Login page for the TPR admin portal.
 *
 * Offers two authentication methods via a radio selection:
 *  - **OAuth2 / Entra ID** — redirects into the backend-driven Microsoft sign-in.
 *  - **Personal Access Token** — a `ccr_…` token pasted directly (with a security
 *    warning, since it is persisted in localStorage).
 *
 * When {@link environment.demoModeEnabled} is set (dev builds only) the page also
 * renders a **Demo Account** section with one-click sign-in buttons for the seed
 * accounts (Alice/Bob/Carol) so the portal can be exercised without an OAuth2
 * round-trip.
 *
 * If the OAuth2 provider redirects back with an `?error=…` query parameter (for
 * example when the user cancels the Microsoft prompt) the page falls back to the
 * PAT panel and surfaces a friendly message pointing at the demo/token options.
 *
 * After a successful PAT validation the user is sent to the `returnUrl` supplied
 * by {@link AuthGuard} (defaults to `/admin`).
 */
@Component({
  selector: 'app-login',
  standalone: true,
  imports: [CommonModule, FormsModule, PageHelpButtonComponent],
  templateUrl: './login.component.html',
  styleUrl: './login.component.scss',
})
export class LoginComponent implements OnInit {
  private readonly auth = inject(AuthService);
  private readonly router = inject(Router);
  private readonly route = inject(ActivatedRoute);

  readonly method = signal<AuthMethod>('oauth2');
  patToken = '';
  readonly loading = signal(false);
  readonly error = signal<string | null>(null);

  /** Whether the demo-account shortcuts should be rendered (dev builds only). */
  readonly demoModeEnabled = environment.demoModeEnabled;
  /** Seed accounts offered for one-click login when {@link demoModeEnabled}. */
  readonly demoAccounts: DemoAccount[] = environment.demoAccounts;

  private get returnUrl(): string {
    return this.route.snapshot.queryParamMap.get('returnUrl') || '/admin';
  }

  ngOnInit(): void {
    // Spring Security redirects back to /login?error=… when the OAuth2 flow is
    // aborted or fails. Fall back to the PAT panel and explain the options.
    if (this.route.snapshot.queryParamMap.has('error')) {
      this.method.set('pat');
      this.error.set(
        'Microsoft login unavailable. You can use a test account or enter a PAT token below.');
    }
  }

  selectMethod(method: AuthMethod): void {
    this.method.set(method);
    this.error.set(null);
  }

  /** Kicks off the Microsoft / Entra ID OAuth2 redirect. */
  loginWithMicrosoft(): void {
    this.loading.set(true);
    this.error.set(null);
    this.auth.loginWithOAuth2();
  }

  /**
   * One-click sign-in with a seeded demo account: stores the account's PAT and
   * navigates straight into the portal. Only reachable when demo mode is on.
   */
  loginAsDemo(account: DemoAccount): void {
    this.error.set(null);
    this.patToken = account.token;
    this.submitPat();
  }

  /** Validates and stores a pasted PAT, then navigates into the portal. */
  submitPat(): void {
    const token = this.patToken.trim();
    if (!token) {
      this.error.set('Please enter a Personal Access Token.');
      return;
    }

    this.loading.set(true);
    this.error.set(null);
    this.auth.setToken(token);

    this.auth.checkSession().subscribe((ok) => {
      this.loading.set(false);
      if (ok) {
        this.router.navigateByUrl(this.returnUrl);
      } else {
        // Invalid token: roll back so a bad credential is not left behind.
        this.auth.logout().subscribe();
        this.error.set('Invalid or expired token. Please check it and try again.');
      }
    });
  }
}
