import { Component, computed, inject, signal } from '@angular/core';
import { CommonModule } from '@angular/common';
import {
  AbstractControl,
  FormBuilder,
  ReactiveFormsModule,
  ValidationErrors,
  Validators,
} from '@angular/forms';
import { ActivatedRoute, Router, RouterModule } from '@angular/router';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FieldErrors, ItemService, toApiError } from '@tpr/shared/api';
import { AuthService } from '@tpr/shared/auth';
import {
  CreateItemPayload,
  ITEM_TYPES,
  ItemType,
  TprItem,
  UpdateItemPayload,
} from '@tpr/shared/types';

/** Fails a control whose value is present but only whitespace (mirrors @NotBlank). */
function notBlank(control: AbstractControl): ValidationErrors | null {
  const value = control.value;
  return typeof value === 'string' && value.trim().length === 0
    ? { notBlank: true }
    : null;
}

/** Human-readable labels used to build validation messages. */
const LABELS: Record<string, string> = {
  name: 'Name',
  displayName: 'Display name',
  description: 'Description',
  type: 'Type',
};

/**
 * Create / edit form for a catalog item.
 *
 * A single component serves both modes, selected by the route's `data.mode`:
 *  - **create** (`/admin/items/new`) — all fields editable; scope is always
 *    USER (auto-filled from the authenticated user's id); submits `POST /items`.
 *  - **edit** (`/admin/items/:id/edit`) — only display name and description
 *    are editable; name and type are read-only. Submits `PUT /items/{id}`.
 *
 * Client-side validators mirror the backend Bean Validation rules exactly.
 * Server-side 400 responses are surfaced beneath the matching control, and
 * 403 / 409 map to a form-level banner.
 */
@Component({
  selector: 'app-item-form',
  standalone: true,
  imports: [CommonModule, ReactiveFormsModule, RouterModule],
  templateUrl: './item-form.component.html',
  styleUrl: './item-form.component.scss',
})
export class ItemFormComponent {
  private readonly fb = inject(FormBuilder);
  private readonly itemService = inject(ItemService);
  private readonly authService = inject(AuthService);
  private readonly route = inject(ActivatedRoute);
  private readonly router = inject(Router);

  readonly itemTypes = ITEM_TYPES;

  readonly mode = signal<'create' | 'edit'>('create');
  readonly isEdit = computed(() => this.mode() === 'edit');
  readonly itemId = signal<string | null>(null);
  readonly item = signal<TprItem | null>(null);

  readonly loading = signal(false);
  readonly submitting = signal(false);
  readonly loadError = signal<string | null>(null);
  readonly formError = signal<string | null>(null);
  readonly serverFieldErrors = signal<FieldErrors>({});
  readonly submitAttempted = signal(false);

  readonly form = this.fb.group({
    name: this.fb.control('', {
      nonNullable: true,
      validators: [Validators.required, notBlank],
    }),
    displayName: this.fb.control('', {
      nonNullable: true,
      validators: [Validators.required, notBlank],
    }),
    description: this.fb.control('', { nonNullable: true }),
    type: this.fb.control<ItemType | ''>('', {
      nonNullable: true,
      validators: [Validators.required],
    }),
  });

  constructor() {
    const mode =
      this.route.snapshot.data['mode'] === 'edit' ? 'edit' : 'create';
    this.mode.set(mode);

    this.form.valueChanges.pipe(takeUntilDestroyed()).subscribe(() => {
      if (Object.keys(this.serverFieldErrors()).length > 0) {
        this.serverFieldErrors.set({});
      }
    });

    if (mode === 'edit') {
      this.form.controls.name.disable();
      this.form.controls.type.disable();

      const id = this.route.snapshot.paramMap.get('id');
      this.itemId.set(id);
      if (id) {
        this.loadItem(id);
      }
    }
  }

  private loadItem(id: string): void {
    this.loading.set(true);
    this.loadError.set(null);
    this.itemService.getById(id).subscribe({
      next: (item) => {
        this.item.set(item);
        this.form.patchValue({
          name: item.name,
          displayName: item.displayName,
          description: item.description ?? '',
          type: item.type,
        });
        this.loading.set(false);
      },
      error: (err) => {
        this.loading.set(false);
        this.loadError.set(toApiError(err).message);
      },
    });
  }

  submit(): void {
    this.submitAttempted.set(true);
    this.formError.set(null);
    this.serverFieldErrors.set({});

    if (this.form.invalid) {
      this.form.markAllAsTouched();
      return;
    }

    this.submitting.set(true);
    const request$ = this.isEdit()
      ? this.itemService.update(this.itemId() as string, this.updatePayload())
      : this.itemService.create(this.createPayload());

    request$.subscribe({
      next: (item) => {
        this.submitting.set(false);
        this.router.navigate(['/admin/items', item.id]);
      },
      error: (err) => {
        this.submitting.set(false);
        const apiError = toApiError(err as Parameters<typeof toApiError>[0]);
        if (apiError.status === 400 && Object.keys(apiError.fields).length > 0) {
          this.serverFieldErrors.set(apiError.fields);
        }
        this.formError.set(apiError.message);
      },
    });
  }

  cancel(): void {
    if (this.isEdit() && this.itemId()) {
      this.router.navigate(['/admin/items', this.itemId()]);
    } else {
      this.router.navigate(['/admin/items']);
    }
  }

  fieldError(name: string): string | null {
    const control = this.form.get(name);
    if (!control) return null;
    if (!control.touched && !this.submitAttempted()) return null;
    const server = this.serverFieldErrors()[name];
    if (server) return server;
    if (control.valid) return null;
    if (control.hasError('required') || control.hasError('notBlank')) {
      return `${LABELS[name] ?? name} is required.`;
    }
    return `${LABELS[name] ?? name} is invalid.`;
  }

  hasError(name: string): boolean {
    return this.fieldError(name) !== null;
  }

  private createPayload(): CreateItemPayload {
    const raw = this.form.getRawValue();
    const userId = this.authService.currentUser()?.userId ?? '';
    return {
      name: raw.name.trim(),
      displayName: raw.displayName.trim(),
      description: raw.description.trim() || undefined,
      type: raw.type as ItemType,
      scopeType: 'USER',
      scopeId: userId,
    };
  }

  private updatePayload(): UpdateItemPayload {
    const raw = this.form.getRawValue();
    return {
      displayName: raw.displayName.trim(),
      description: raw.description.trim() || undefined,
    };
  }
}
