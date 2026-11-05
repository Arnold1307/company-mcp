import { Component, OnInit, computed, inject, signal } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { GovernanceService, toApiError } from '@tpr/shared/api';
import {
  DATA_CLASSIFICATIONS,
  DataClassification,
  ModelApproval,
  RunLedgerEntry,
} from '@tpr/shared/types';

function emptyDraft(): ModelApproval {
  return {
    modelId: '',
    displayName: '',
    provider: '',
    maxClassification: 'INTERNAL',
    hostingType: '',
    description: '',
    active: true,
  };
}

/**
 * ADMIN area for the model registry and the run ledger. The backend answers 403 for
 * other roles; the page then shows the error and no data.
 *
 * The comparison log is not shown here: its endpoint needs the service token.
 */
@Component({
  selector: 'app-governance',
  standalone: true,
  imports: [CommonModule, FormsModule],
  templateUrl: './governance.component.html',
  styleUrls: ['./governance.component.scss'],
})
export class GovernanceComponent implements OnInit {
  private readonly governance = inject(GovernanceService);

  readonly classifications = DATA_CLASSIFICATIONS;

  // Model registry
  readonly registry = signal<ModelApproval[]>([]);
  readonly registryLoading = signal(true);
  readonly registryError = signal<string | null>(null);
  readonly draft = signal<ModelApproval>(emptyDraft());
  readonly editing = signal(false);
  readonly saving = signal(false);
  readonly saveError = signal<string | null>(null);

  // Run ledger
  readonly from = signal('');
  readonly to = signal('');
  readonly runs = signal<RunLedgerEntry[]>([]);
  readonly runsLoading = signal(false);
  readonly runsError = signal<string | null>(null);
  readonly totalEur = computed(() =>
    this.runs().reduce((sum, run) => sum + run.costEur, 0),
  );

  ngOnInit(): void {
    this.loadRegistry();
    this.loadRuns();
  }

  loadRegistry(): void {
    this.registryLoading.set(true);
    this.registryError.set(null);
    this.governance.listRegistry().subscribe({
      next: (models) => {
        this.registry.set(models);
        this.registryLoading.set(false);
      },
      error: (err) => {
        this.registryLoading.set(false);
        this.registryError.set(toApiError(err).message);
      },
    });
  }

  startNew(): void {
    this.draft.set(emptyDraft());
    this.saveError.set(null);
    this.editing.set(true);
  }

  startEdit(model: ModelApproval): void {
    this.draft.set({ ...model });
    this.saveError.set(null);
    this.editing.set(true);
  }

  cancelEdit(): void {
    this.editing.set(false);
    this.saveError.set(null);
  }

  patch(changes: Partial<ModelApproval>): void {
    this.draft.update((current) => ({ ...current, ...changes }));
  }

  save(): void {
    const model = this.draft();
    const modelId = model.modelId.trim();
    if (!modelId) {
      this.saveError.set('Model id is required.');
      return;
    }
    this.saving.set(true);
    this.saveError.set(null);
    this.governance.saveRegistry({ ...model, modelId }).subscribe({
      next: () => {
        this.saving.set(false);
        this.editing.set(false);
        this.loadRegistry();
      },
      error: (err) => {
        this.saving.set(false);
        this.saveError.set(toApiError(err).message);
      },
    });
  }

  loadRuns(): void {
    this.runsLoading.set(true);
    this.runsError.set(null);
    this.governance
      .ledger(this.from() || undefined, this.to() || undefined)
      .subscribe({
        next: (runs) => {
          this.runs.set(runs);
          this.runsLoading.set(false);
        },
        error: (err) => {
          this.runsLoading.set(false);
          this.runsError.set(toApiError(err).message);
        },
      });
  }

  classificationLabel(value: DataClassification | null): string {
    return value ?? '—';
  }
}
