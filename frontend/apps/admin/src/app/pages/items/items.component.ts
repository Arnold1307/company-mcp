import { Component, inject, signal } from '@angular/core';
import { CommonModule } from '@angular/common';
import { Router, RouterModule } from '@angular/router';
import { ItemService } from '@tpr/shared/api';
import { ItemBundle } from '@tpr/shared/types';
import { SkillBrowserComponent } from '../../components/skill-browser/skill-browser.component';

/**
 * Dedicated "Skills & Items" browser page. Shares the {@link SkillBrowserComponent}
 * with the dashboard, but presented full-width as the primary catalog view, plus
 * a "New item" action that routes to the create form and an "Import Bundle" action.
 */
@Component({
  selector: 'app-items',
  standalone: true,
  imports: [CommonModule, RouterModule, SkillBrowserComponent],
  template: `
    <header class="page-head">
      <div class="page-head__text">
        <h1 class="page-head__title">MCP</h1>
        <p class="page-head__subtitle">
          Browse and filter every MCP available to you.
        </p>
      </div>
      <div class="page-head__actions">
        <label class="page-head__import" [class.page-head__import--disabled]="importing()">
          <input
            type="file"
            accept=".json"
            (change)="onFileSelected($event)"
            [disabled]="importing()"
            class="page-head__file-input"
          />
          {{ importing() ? 'Importing…' : '↑ Import Bundle' }}
        </label>
        <a class="page-head__new" routerLink="/admin/items/new">+ New MCP</a>
      </div>
    </header>

    @if (importError()) {
      <div class="page-head__banner page-head__banner--error" role="alert">
        {{ importError() }}
      </div>
    }

    @if (importSuccess()) {
      <div class="page-head__banner page-head__banner--success" role="status">
        {{ importSuccess() }}
      </div>
    }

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
      .page-head__text {
        flex: 1 1 auto;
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
      .page-head__actions {
        display: flex;
        align-items: center;
        gap: 0.75rem;
        flex-wrap: wrap;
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
      .page-head__import {
        display: inline-flex;
        align-items: center;
        padding: 0.55rem 0.95rem;
        border-radius: 10px;
        border: 1px solid var(--tpr-border);
        background: var(--tpr-surface);
        color: var(--tpr-fg);
        font-weight: 600;
        font-size: 0.88rem;
        cursor: pointer;
        transition: border-color 0.15s ease;

        &:hover:not(&--disabled) {
          border-color: var(--tpr-accent);
          color: var(--tpr-accent);
        }

        &--disabled {
          opacity: 0.6;
          cursor: not-allowed;
        }
      }
      .page-head__file-input {
        display: none;
      }
      .page-head__banner {
        margin-bottom: 1rem;
        padding: 0.75rem 1rem;
        border-radius: 8px;
        font-size: 0.88rem;
        font-weight: 500;

        &--error {
          background: var(--tpr-danger-soft);
          border: 1px solid var(--tpr-danger);
          color: var(--tpr-danger);
        }
        &--success {
          background: rgba(34, 197, 94, 0.12);
          border: 1px solid var(--tpr-success);
          color: var(--tpr-success);
        }
      }
    `,
  ],
})
export class ItemsComponent {
  private readonly itemService = inject(ItemService);
  private readonly router = inject(Router);

  readonly importing = signal(false);
  readonly importError = signal<string | null>(null);
  readonly importSuccess = signal<string | null>(null);

  onFileSelected(event: Event): void {
    const input = event.target as HTMLInputElement;
    if (!input.files || input.files.length === 0) return;
    const file = input.files[0];
    const reader = new FileReader();
    this.importing.set(true);
    this.importError.set(null);
    this.importSuccess.set(null);

    reader.onload = () => {
      try {
        const text = reader.result as string;
        const bundle = JSON.parse(text) as ItemBundle;
        this.processImport(bundle);
      } catch (err: unknown) {
        const msg = err instanceof Error ? err.message : 'Invalid JSON bundle file';
        this.importError.set(msg);
        this.importing.set(false);
      }
    };
    reader.onerror = () => {
      this.importError.set('Failed to read bundle file');
      this.importing.set(false);
    };
    reader.readAsText(file);
    input.value = '';
  }

  processImport(bundle: ItemBundle): void {
    this.itemService.importBundle(bundle).subscribe({
      next: (result) => {
        this.importing.set(false);
        if (!result.imported || !result.itemId) {
          this.importError.set(result.conflicts.join('; ') || 'The bundle could not be imported.');
          return;
        }
        this.importSuccess.set('Bundle imported successfully.');
        this.router.navigate(['/admin/items', result.itemId]);
      },
      error: (err: { error?: { message?: string } }) => {
        this.importError.set(err?.error?.message || 'Failed to import bundle.');
        this.importing.set(false);
      },
    });
  }
}
