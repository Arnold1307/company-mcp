import { Component, inject } from '@angular/core';
import { CommonModule } from '@angular/common';
import { Router } from '@angular/router';
import { AuthService } from '@tpr/shared/auth';

/**
 * Placeholder admin landing page. Task 5 replaces the body with the real
 * dashboard (item list, analytics). It exists here so the {@link authGuard}
 * has a protected route to defend and the logout action has a home.
 */
@Component({
  selector: 'app-dashboard',
  standalone: true,
  imports: [CommonModule],
  template: `
    <main class="dashboard">
      <h1>TPR Admin Dashboard</h1>
      <p>You are signed in.</p>
      <button type="button" (click)="logout()">Sign out</button>
    </main>
  `,
  styles: [
    `
      .dashboard {
        max-width: 60rem;
        margin: 0 auto;
        padding: 2rem 1.5rem;
      }
    `,
  ],
})
export class DashboardComponent {
  private readonly auth = inject(AuthService);
  private readonly router = inject(Router);

  logout(): void {
    this.auth.logout().subscribe(() => this.router.navigateByUrl('/login'));
  }
}
