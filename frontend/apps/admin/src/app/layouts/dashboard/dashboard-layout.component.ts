import { Component, signal } from '@angular/core';
import { CommonModule } from '@angular/common';
import { RouterModule } from '@angular/router';
import { NavbarComponent } from '../navbar/navbar.component';
import { SidebarComponent } from '../sidebar/sidebar.component';

/**
 * Chrome for the authenticated admin area: a sticky top {@link NavbarComponent},
 * a collapsible {@link SidebarComponent}, and a `<router-outlet>` for the active
 * child page.
 *
 * Layout behaviour:
 *  - **Desktop** — the sidebar is a fixed rail beside the content.
 *  - **Mobile** — the sidebar becomes an off-canvas drawer toggled by the navbar
 *    hamburger ({@link toggleSidebar}). A scrim behind it closes the drawer, as
 *    does activating any navigation link ({@link closeSidebar}).
 */
@Component({
  selector: 'app-dashboard-layout',
  standalone: true,
  imports: [CommonModule, RouterModule, NavbarComponent, SidebarComponent],
  templateUrl: './dashboard-layout.component.html',
  styleUrl: './dashboard-layout.component.scss',
})
export class DashboardLayoutComponent {
  /** Whether the off-canvas drawer is open (mobile only). */
  readonly sidebarOpen = signal(false);

  toggleSidebar(): void {
    this.sidebarOpen.update((open) => !open);
  }

  closeSidebar(): void {
    this.sidebarOpen.set(false);
  }
}
