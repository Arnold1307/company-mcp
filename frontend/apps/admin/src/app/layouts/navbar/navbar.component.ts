import { Component, EventEmitter, Output, inject, signal } from '@angular/core';
import { CommonModule } from '@angular/common';
import { Router } from '@angular/router';
import { AuthService } from '@tpr/shared/auth';
import { ThemeService } from '../../services/theme.service';

/**
 * Sticky top navigation bar for the admin portal.
 *
 * Responsibilities:
 *  - **Branding** — the "TPR Platform" wordmark / logo.
 *  - **Sidebar toggle** — a hamburger button (visible on mobile) that asks the
 *    parent layout to open/close the off-canvas sidebar via {@link toggleSidebar}.
 *  - **Search** — a placeholder search box. The real search experience is wired
 *    up in Task 8; for now it emits its query so a future host can consume it.
 *  - **Dark-mode toggle** — flips {@link ThemeService} between light and dark.
 *  - **User menu** — a small dropdown with the current session and a sign-out
 *    action that clears the token and returns to `/login`.
 */
@Component({
  selector: 'app-navbar',
  standalone: true,
  imports: [CommonModule],
  templateUrl: './navbar.component.html',
  styleUrl: './navbar.component.scss',
})
export class NavbarComponent {
  private readonly auth = inject(AuthService);
  private readonly router = inject(Router);
  private readonly theme = inject(ThemeService);

  /** Emitted when the hamburger button is pressed (mobile sidebar toggle). */
  @Output() readonly toggleSidebar = new EventEmitter<void>();
  /** Emitted with the current query whenever the search box changes. */
  @Output() readonly searchChange = new EventEmitter<string>();

  readonly query = signal('');
  readonly userMenuOpen = signal(false);

  /** Effective dark state, used to render the correct toggle icon/label. */
  get isDark(): boolean {
    return this.theme.isDark();
  }

  onSidebarToggle(): void {
    this.toggleSidebar.emit();
  }

  onSearch(value: string): void {
    this.query.set(value);
    this.searchChange.emit(value.trim());
  }

  toggleTheme(): void {
    this.theme.toggle();
  }

  toggleUserMenu(): void {
    this.userMenuOpen.update((open) => !open);
  }

  closeUserMenu(): void {
    this.userMenuOpen.set(false);
  }

  logout(): void {
    this.closeUserMenu();
    this.auth.logout().subscribe(() => this.router.navigateByUrl('/login'));
  }
}
