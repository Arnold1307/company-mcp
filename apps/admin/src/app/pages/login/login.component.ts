import { Component, inject } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { ActivatedRoute, Router } from '@angular/router';
import { AuthMethod, AuthService } from '@tpr/shared/auth';

/**
 * Login page for the TPR admin portal.
 *
 * Offers two authentication methods via a radio selection:
 *  - **OAuth2 / Entra ID** — redirects into the backend-driven Microsoft sign-in.
 *  - **Personal Access Token** — a `ccr_…` token pasted directly (with a security
 *    warning, since it is persisted in localStorage).
 *
 * After a successful PAT validation the user is sent to the `returnUrl` supplied
 * by {@link AuthGuard} (defaults to `/admin`).
 */
@Component({
  selector: 'app-login',
  standalone: true,
  imports: [CommonModule, FormsModule],
  templateUrl: './login.component.html',
  styleUrl: './login.component.scss',
})
export class LoginComponent {
  private readonly auth = inject(AuthService);
  private readonly router = inject(Router);
  private readonly route = inject(ActivatedRoute);

  method: AuthMethod = 'oauth2';
  patToken = '';
  loading = false;
  error: string | null = null;

  private get returnUrl(): string {
    return this.route.snapshot.queryParamMap.get('returnUrl') || '/admin';
  }

  selectMethod(method: AuthMethod): void {
    this.method = method;
    this.error = null;
  }

  /** Kicks off the Microsoft / Entra ID OAuth2 redirect. */
  loginWithMicrosoft(): void {
    this.loading = true;
    this.error = null;
    this.auth.loginWithOAuth2();
  }

  /** Validates and stores a pasted PAT, then navigates into the portal. */
  submitPat(): void {
    const token = this.patToken.trim();
    if (!token) {
      this.error = 'Please enter a Personal Access Token.';
      return;
    }

    this.loading = true;
    this.error = null;
    this.auth.setToken(token);

    this.auth.checkSession().subscribe((ok) => {
      this.loading = false;
      if (ok) {
        this.router.navigateByUrl(this.returnUrl);
      } else {
        // Invalid token: roll back so a bad credential is not left behind.
        this.auth.logout().subscribe();
        this.error = 'Invalid or expired token. Please check it and try again.';
      }
    });
  }
}
