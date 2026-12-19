import { Component, EventEmitter, OnDestroy, OnInit, Output, inject, signal } from '@angular/core';
import { CommonModule } from '@angular/common';
import { Router, RouterModule } from '@angular/router';
import { Subscription } from 'rxjs';
import { AuthService } from '@tpr/shared/auth';
import { NotificationApiService, SearchService } from '@tpr/shared/api';
import { SearchHit } from '@tpr/shared/types';
import { ThemeService } from '../../services/theme.service';
import { PageHelpButtonComponent } from '../dashboard/page-help-button.component';

/**
 * Sticky top navigation bar for the admin portal.
 *
 * Responsibilities:
 *  - **Branding** — the "TPR Platform" wordmark / logo.
 *  - **Sidebar toggle** — a hamburger button (visible on mobile) that asks the
 *    parent layout to open/close the off-canvas sidebar via {@link toggleSidebar}.
 *  - **Hybrid Search** — queries `/api/v1/search` and renders instant suggestions.
 *  - **Notifications** — unread counter badge + live SSE updates.
 *  - **Dark-mode toggle** — flips {@link ThemeService} between light and dark.
 *  - **User menu** — a small dropdown with the current session and a sign-out
 *    action that clears the token and returns to `/login`.
 */
@Component({
  selector: 'app-navbar',
  standalone: true,
  imports: [CommonModule, RouterModule, PageHelpButtonComponent],
  templateUrl: './navbar.component.html',
  styleUrl: './navbar.component.scss',
})
export class NavbarComponent implements OnInit, OnDestroy {
  private readonly auth = inject(AuthService);
  private readonly router = inject(Router);
  private readonly theme = inject(ThemeService);
  private readonly searchService = inject(SearchService, { optional: true });
  private readonly notificationsApi = inject(NotificationApiService, { optional: true });

  /** Emitted when the hamburger button is pressed (mobile sidebar toggle). */
  @Output() readonly toggleSidebar = new EventEmitter<void>();
  /** Emitted with the current query whenever the search box changes. */
  @Output() readonly searchChange = new EventEmitter<string>();

  readonly query = signal('');
  readonly userMenuOpen = signal(false);

  readonly searchHits = signal<SearchHit[]>([]);
  readonly searching = signal(false);
  readonly unreadNotifications = signal(0);

  private notifSub: Subscription | null = null;

  ngOnInit(): void {
    if (!this.notificationsApi) return;
    this.notificationsApi.unreadCount().subscribe({
      next: (res) => this.unreadNotifications.set(res.unreadCount ?? 0),
      error: () => void 0,
    });
    this.notifSub = this.notificationsApi.stream().subscribe({
      next: (ev) => {
        if (ev.event === 'unread') {
          try {
            const parsed = JSON.parse(ev.data);
            if (typeof parsed.unreadCount === 'number') {
              this.unreadNotifications.set(parsed.unreadCount);
            }
          } catch {
            // ignore non-json heartbeat
          }
        } else {
          this.notificationsApi?.unreadCount().subscribe({
            next: (res) => this.unreadNotifications.set(res.unreadCount ?? 0),
          });
        }
      },
      error: () => void 0,
    });
  }

  ngOnDestroy(): void {
    this.notifSub?.unsubscribe();
  }

  /** Effective dark state, used to render the correct toggle icon/label. */
  get isDark(): boolean {
    return this.theme.isDark();
  }

  onSidebarToggle(): void {
    this.toggleSidebar.emit();
  }

  onSearch(value: string): void {
    this.query.set(value);
    const trimmed = value.trim();
    this.searchChange.emit(trimmed);

    if (trimmed.length < 2 || !this.searchService) {
      this.searchHits.set([]);
      return;
    }

    this.searching.set(true);
    this.searchService.search(trimmed, undefined, 5).subscribe({
      next: (hits) => {
        this.searchHits.set(hits);
        this.searching.set(false);
      },
      error: () => {
        this.searchHits.set([]);
        this.searching.set(false);
      },
    });
  }

  selectHit(hit: SearchHit): void {
    this.query.set('');
    this.searchHits.set([]);
    this.router.navigate(['/admin/items', hit.itemId]);
  }

  closeSearchResults(): void {
    this.searchHits.set([]);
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
