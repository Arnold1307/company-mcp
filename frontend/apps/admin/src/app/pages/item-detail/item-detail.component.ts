import { Component, inject, signal } from '@angular/core';
import { CommonModule } from '@angular/common';
import { ActivatedRoute, Router, RouterModule } from '@angular/router';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { ItemService, toApiError } from '@tpr/shared/api';
import { TprItem } from '@tpr/shared/types';

/**
 * Read-only view of a single catalog item (`GET /api/v1/items/{id}`) with Edit
 * and Delete actions.
 *
 * Delete is a two-step interaction: the first click reveals an inline
 * confirmation, the second performs `DELETE /items/{id}`. Server errors are
 * surfaced in-place — 403 when the principal lacks the admin/editor role, and
 * 409 when the backend refuses the delete (a PFLICHT item or one with active
 * subscriptions).
 */
@Component({
  selector: 'app-item-detail',
  standalone: true,
  imports: [CommonModule, RouterModule],
  templateUrl: './item-detail.component.html',
  styleUrl: './item-detail.component.scss',
})
export class ItemDetailComponent {
  private readonly itemService = inject(ItemService);
  private readonly route = inject(ActivatedRoute);
  private readonly router = inject(Router);

  readonly item = signal<TprItem | null>(null);
  readonly loading = signal(false);
  readonly loadError = signal<string | null>(null);

  /** Whether the inline "are you sure?" delete confirmation is showing. */
  readonly confirmingDelete = signal(false);
  readonly deleting = signal(false);
  /** Error surfaced from a failed delete (403 / 409 / network). */
  readonly deleteError = signal<string | null>(null);

  constructor() {
    this.route.paramMap.pipe(takeUntilDestroyed()).subscribe((params) => {
      const id = params.get('id');
      if (id) {
        this.load(id);
      }
    });
  }

  private load(id: string): void {
    this.loading.set(true);
    this.loadError.set(null);
    this.confirmingDelete.set(false);
    this.deleteError.set(null);
    this.itemService.getById(id).subscribe({
      next: (item) => {
        this.item.set(item);
        this.loading.set(false);
      },
      error: (err) => {
        this.item.set(null);
        this.loading.set(false);
        this.loadError.set(toApiError(err).message);
      },
    });
  }

  edit(): void {
    const item = this.item();
    if (item) {
      this.router.navigate(['/admin/items', item.id, 'edit']);
    }
  }

  askDelete(): void {
    this.deleteError.set(null);
    this.confirmingDelete.set(true);
  }

  cancelDelete(): void {
    this.confirmingDelete.set(false);
  }

  confirmDelete(): void {
    const item = this.item();
    if (!item) {
      return;
    }
    this.deleting.set(true);
    this.deleteError.set(null);
    this.itemService.delete(item.id).subscribe({
      next: () => {
        this.deleting.set(false);
        this.confirmingDelete.set(false);
        this.router.navigate(['/admin/items']);
      },
      error: (err) => {
        this.deleting.set(false);
        this.deleteError.set(toApiError(err).message);
      },
    });
  }
}
