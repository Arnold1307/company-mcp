import { Component } from '@angular/core';
import { CommonModule } from '@angular/common';
import { SkillBrowserComponent } from '../../components/skill-browser/skill-browser.component';

/**
 * Admin landing page. Renders a short heading and embeds the
 * {@link SkillBrowserComponent}, which lists the catalog items resolved for the
 * signed-in principal. The surrounding chrome (navbar + sidebar) is provided by
 * the {@link DashboardLayoutComponent} parent route.
 */
@Component({
  selector: 'app-dashboard',
  standalone: true,
  imports: [CommonModule, SkillBrowserComponent],
  template: `
    <header class="page-head">
      <h1 class="page-head__title">Dashboard</h1>
      <p class="page-head__subtitle">
        Tools, prompts and resources resolved for your effective set.
      </p>
    </header>

    <app-skill-browser></app-skill-browser>
  `,
  styles: [
    `
      .page-head {
        margin: 0 0 1.25rem;
      }
      .page-head__title {
        margin: 0;
        font-size: 1.5rem;
        font-weight: 700;
      }
      .page-head__subtitle {
        margin: 0.25rem 0 0;
        color: var(--tpr-muted);
      }
    `,
  ],
})
export class DashboardComponent {}
