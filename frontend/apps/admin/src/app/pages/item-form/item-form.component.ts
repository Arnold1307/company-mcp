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
import {
  ENFORCEMENTS,
  Enforcement,
  CreateItemPayload,
  ITEM_TYPES,
  ItemType,
  SCOPE_TYPES,
  ScopeType,
  TprItem,
  UpdateItemPayload,
} from '@tpr/shared/types';

/** UUID (any version) used to pre-validate the scope id before hitting the API. */
const UUID_RE =
  /^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$/;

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
  scopeType: 'Scope',
  scopeId: 'Scope ID',
  enforcement: 'Enforcement',
};

/**
 * Create / edit form for a catalog item.
 *
 * A single component serves both modes, selected by the route's `data.mode`:
 *  - **create** (`/admin/items/new`) — all fields editable; submits `POST /items`.
 *  - **edit** (`/admin/items/:id/edit`) — only the mutable attributes
 *    (display name, description, enforcement) are editable; name, type and scope
 *    are shown read-only because the backend `UpdateItemRequest` does not accept
 *    them. Submits `PUT /items/{id}`.
 *
 * Client-side validators mirror the backend Bean Validation rules exactly
 * (`@NotBlank`, `@NotNull`, `@Pattern` enum constraints). Server-side 400
 * responses are still handled: their per-field messages are surfaced beneath the
 * matching control, and 403 (RBAC) / 409 (conflict) map to a form-level banner.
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
  private readonly route = inject(ActivatedRoute);
  private readonly router = inject(Router);

  readonly itemTypes = ITEM_TYPES;
  readonly scopeTypes = SCOPE_TYPES;
  readonly enforcements = ENFORCEMENTS;

  readonly mode = signal<'create' | 'edit'>('create');
  readonly isEdit = computed(() => this.mode() === 'edit');
  readonly itemId = signal<string | null>(null);
  readonly item = signal<TprItem | null>(null);

  /** True while the existing item is being fetched (edit mode only). */
  readonly loading = signal(false);
  /** True while a create/update request is in flight. */
  readonly submitting = signal(false);
  /** Fatal load error (edit mode) — the form cannot be shown. */
  readonly loadError = signal<string | null>(null);
  /** Form-level error banner (403 / 409 / network / generic). */
  readonly formError = signal<string | null>(null);
  /** Per-field messages returned by a server-side 400 validation failure. */
  readonly serverFieldErrors = signal<FieldErrors>({});
  /** Set once the user tries to submit, so errors surface even for untouched fields. */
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
    scopeType: this.fb.control<ScopeType | ''>('', {
      nonNullable: true,
      validators: [Validators.required],
    }),
    scopeId: this.fb.control('', {
      nonNullable: true,
      validators: [Validators.required, notBlank, Validators.pattern(UUID_RE)],
    }),
    enforcement: this.fb.control<Enforcement | ''>('', {
      nonNullable: true,
      validators: [Validators.required],
    }),
  });

  constructor() {
    const mode =
      this.route.snapshot.data['mode'] === 'edit' ? 'edit' : 'create';
    this.mode.set(mode);

    // Editing a fresh field invalidates any stale server-side error on it.
    this.form.valueChanges.pipe(takeUntilDestroyed()).subscribe(() => {
      if (Object.keys(this.serverFieldErrors()).length > 0) {
        this.serverFieldErrors.set({});
      }
    });

    if (mode === 'edit') {
      // Name, type and scope are immutable — the backend ignores them on update.
      this.form.controls.name.disable();
      this.form.controls.type.disable();
      this.form.controls.scopeType.disable();
      this.form.controls.scopeId.disable();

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
          scopeType: item.scopeType,
          enforcement: item.enforcement,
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
        this.handleError(err);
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

  /** Resolves the message to show under a control (server error wins over client). */
  fieldError(name: string): string | null {
    const control = this.form.get(name);
    if (!control) {
      return null;
    }
    const show = control.touched || this.submitAttempted();
    if (!show) {
      return null;
    }

    const server = this.serverFieldErrors()[name];
    if (server) {
      return server;
    }
    if (control.valid) {
      return null;
    }
    if (control.hasError('required') || control.hasError('notBlank')) {
      return `${LABELS[name]} is required.`;
    }
    if (control.hasError('pattern')) {
      return name === 'scopeId'
        ? 'Scope ID must be a valid UUID (e.g. a1a1a1a1-0000-4000-8000-000000000001).'
        : `${LABELS[name]} is invalid.`;
    }
    return `${LABELS[name]} is invalid.`;
  }

  /** Whether a control currently shows any error (for `aria-invalid`). */
  hasError(name: string): boolean {
    return this.fieldError(name) !== null;
  }

  private createPayload(): CreateItemPayload {
    const raw = this.form.getRawValue();
    return {
      name: raw.name.trim(),
      displayName: raw.displayName.trim(),
      description: raw.description.trim() || undefined,
      type: raw.type as ItemType,
      scopeType: raw.scopeType as ScopeType,
      scopeId: raw.scopeId.trim(),
      enforcement: raw.enforcement as Enforcement,
    };
  }

  private updatePayload(): UpdateItemPayload {
    const raw = this.form.getRawValue();
    return {
      displayName: raw.displayName.trim(),
      description: raw.description.trim() || undefined,
      enforcement: raw.enforcement as Enforcement,
    };
  }

  private handleError(err: unknown): void {
    const apiError = toApiError(err as Parameters<typeof toApiError>[0]);
    if (apiError.status === 400 && Object.keys(apiError.fields).length > 0) {
      this.serverFieldErrors.set(apiError.fields);
    }
    this.formError.set(apiError.message);
  }
}
