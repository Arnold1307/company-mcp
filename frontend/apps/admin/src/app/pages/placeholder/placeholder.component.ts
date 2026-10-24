import { Component, inject, signal } from '@angular/core';
import { CommonModule } from '@angular/common';
import { ActivatedRoute, RouterModule } from '@angular/router';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';

/**
 * Generic "coming soon" page used by routes whose full implementation lands in a
 * later Stage 2 task (Projects, Settings, and the item detail view). The title
 * and body come from the route's `data`; an optional `:id` route param is echoed
 * so the item-detail placeholder confirms which row was selected.
 *
 * Keeping these as real, routed pages means the sidebar navigation and the item
 * rows have live targets today — no dead links — and swapping in the real page
 * later is a one-line route change.
 */
@Component({
  selector: 'app-placeholder',
  standalone: true,
  imports: [CommonModule, RouterModule],
  template: `
    <section class="placeholder">
      <p class="placeholder__badge">Coming soon</p>
      <h1 class="placeholder__title">{{ title() }}</h1>
      <p class="placeholder__body">{{ message() }}</p>
      @if (itemId()) {
        <p class="placeholder__id">
          Selected item: <code>{{ itemId() }}</code>
        </p>
      }
      <a class="placeholder__back" routerLink="/admin/dashboard">
        ← Back to dashboard
      </a>
    </section>
  `,
  styles: [
    `
      .placeholder {
        max-width: 40rem;
        margin: 3rem auto;
        padding: 2rem;
        text-align: center;
        background: var(--tpr-surface);
        border: 1px dashed var(--tpr-border);
        border-radius: var(--tpr-radius);
      }
      .placeholder__badge {
        display: inline-block;
        margin: 0 0 0.75rem;
        padding: 0.2rem 0.7rem;
        border-radius: 999px;
        background: var(--tpr-accent-soft);
        color: var(--tpr-accent);
        font-size: 0.72rem;
        font-weight: 700;
        text-transform: uppercase;
        letter-spacing: 0.05em;
      }
      .placeholder__title {
        margin: 0 0 0.5rem;
        font-size: 1.5rem;
      }
      .placeholder__body {
        margin: 0 0 1rem;
        color: var(--tpr-muted);
      }
      .placeholder__id code {
        padding: 0.15rem 0.4rem;
        border-radius: 6px;
        background: var(--tpr-surface-2);
      }
      .placeholder__back {
        display: inline-block;
        margin-top: 1rem;
        color: var(--tpr-accent);
        text-decoration: none;
        font-weight: 600;
      }
    `,
  ],
})
export class PlaceholderComponent {
  private readonly route = inject(ActivatedRoute);

  readonly title = signal('Coming soon');
  readonly message = signal('This section will be available in a later task.');
  readonly itemId = signal<string | null>(null);

  constructor() {
    const data = this.route.snapshot.data as { title?: string; message?: string };
    if (data.title) {
      this.title.set(data.title);
    }
    if (data.message) {
      this.message.set(data.message);
    }
    this.route.paramMap.pipe(takeUntilDestroyed()).subscribe((params) => {
      this.itemId.set(params.get('id'));
    });
  }
}
