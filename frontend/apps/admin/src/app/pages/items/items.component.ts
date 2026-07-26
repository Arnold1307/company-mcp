import { Component } from '@angular/core';
import { CommonModule } from '@angular/common';
import { SkillBrowserComponent } from '../../components/skill-browser/skill-browser.component';

/**
 * Dedicated "Skills & Items" browser page. Shares the {@link SkillBrowserComponent}
 * with the dashboard, but presented full-width as the primary catalog view.
 */
@Component({
  selector: 'app-items',
  standalone: true,
  imports: [CommonModule, SkillBrowserComponent],
  template: `
    <header class="page-head">
      <h1 class="page-head__title">Skills &amp; Items</h1>
      <p class="page-head__subtitle">
        Browse and filter every tool, prompt and resource available to you.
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
export class ItemsComponent {}
