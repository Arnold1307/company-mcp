import { Component } from '@angular/core';
import { CommonModule } from '@angular/common';
import { RouterModule } from '@angular/router';
import { SkillBrowserComponent } from '../../components/skill-browser/skill-browser.component';

/**
 * Dedicated "Skills & Items" browser page. Shares the {@link SkillBrowserComponent}
 * with the dashboard, but presented full-width as the primary catalog view, plus
 * a "New item" action that routes to the create form.
 */
@Component({
  selector: 'app-items',
  standalone: true,
  imports: [CommonModule, RouterModule, SkillBrowserComponent],
  template: `
    <header class="page-head">
      <div class="page-head__text">
        <h1 class="page-head__title">Skills &amp; Items</h1>
        <p class="page-head__subtitle">
          Browse and filter every tool, prompt and resource available to you.
        </p>
      </div>
      <a class="page-head__new" routerLink="/admin/items/new">+ New item</a>
    </header>

    <app-skill-browser></app-skill-browser>
  `,
  styles: [
    `
      .page-head {
        display: flex;
        align-items: flex-start;
        justify-content: space-between;
        gap: 1rem;
        flex-wrap: wrap;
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
      .page-head__new {
        flex: 0 0 auto;
        padding: 0.55rem 1rem;
        border-radius: 10px;
        background: var(--tpr-accent);
        color: var(--tpr-accent-fg);
        font-weight: 600;
        text-decoration: none;
      }
      .page-head__new:hover {
        filter: brightness(1.05);
      }
    `,
  ],
})
export class ItemsComponent {}
