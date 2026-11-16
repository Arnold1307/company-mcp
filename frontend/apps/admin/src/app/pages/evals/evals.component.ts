import { Component, OnInit, inject, signal } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { EvalApiService, toApiError } from '@tpr/shared/api';
import {
  EvalCaseDef,
  EvalModelRef,
  EvalRunListItem,
  EvalRunResponse,
  SkillVariant,
} from '@tpr/shared/types';

@Component({
  selector: 'app-evals',
  standalone: true,
  imports: [CommonModule, FormsModule],
  templateUrl: './evals.component.html',
})
export class EvalsComponent implements OnInit {
  private readonly evalApi = inject(EvalApiService);

  readonly models = signal<EvalModelRef[]>([]);
  readonly selectedModels = signal<Record<string, boolean>>({});
  readonly history = signal<EvalRunListItem[]>([]);
  readonly result = signal<EvalRunResponse | null>(null);
  readonly running = signal(false);
  readonly error = signal<string | null>(null);

  readonly variants = signal<SkillVariant[]>([
    {
      label: 'Standard Skill v1',
      markdown: '---\nname: spring-boot-eval\n---\n# Regeln\nVerwende Virtual Threads und RFC 7807 ProblemDetail.',
    },
  ]);

  readonly cases = signal<EvalCaseDef[]>([
    {
      name: 'Virtual Threads Check',
      prompt: 'Wie aktiviere ich Virtual Threads in Spring Boot?',
      mustContain: ['virtual'],
      mustNotContain: ['Thread.sleep'],
    },
  ]);

  ngOnInit(): void {
    this.evalApi.models().subscribe({
      next: (list) => {
        this.models.set(list);
        if (list.length > 0) {
          this.selectedModels.set({ [list[0].model]: true });
        }
      },
      error: (err) => this.error.set(toApiError(err).message),
    });
    this.loadHistory();
  }

  loadHistory(): void {
    this.evalApi.listRuns().subscribe({ next: (h) => this.history.set(h) });
  }

  toggleModel(modelKey: string): void {
    this.selectedModels.update((m) => ({ ...m, [modelKey]: !m[modelKey] }));
  }

  addVariant(): void {
    this.variants.update((v) => [...v, { label: `Variante ${v.length + 1}`, markdown: '' }]);
  }

  removeVariant(idx: number): void {
    this.variants.update((v) => v.filter((_, i) => i !== idx));
  }

  addCase(): void {
    this.cases.update((c) => [...c, { name: `Testfall ${c.length + 1}`, prompt: '', mustContain: [], mustNotContain: [] }]);
  }

  removeCase(idx: number): void {
    this.cases.update((c) => c.filter((_, i) => i !== idx));
  }

  updateMustContain(idx: number, raw: string): void {
    const list = raw
      .split(',')
      .map((s) => s.trim())
      .filter(Boolean);
    this.cases.update((arr) => arr.map((c, i) => (i === idx ? { ...c, mustContain: list } : c)));
  }

  updateMustNotContain(idx: number, raw: string): void {
    const list = raw
      .split(',')
      .map((s) => s.trim())
      .filter(Boolean);
    this.cases.update((arr) => arr.map((c, i) => (i === idx ? { ...c, mustNotContain: list } : c)));
  }

  runEval(): void {
    const chosenModels = this.models().filter((m) => this.selectedModels()[m.model]);
    if (chosenModels.length === 0) {
      this.error.set('Bitte mindestens ein Modell auswählen.');
      return;
    }
    this.running.set(true);
    this.error.set(null);
    this.evalApi
      .run({
        skills: this.variants(),
        models: chosenModels,
        cases: this.cases(),
      })
      .subscribe({
        next: (res) => {
          this.result.set(res);
          this.running.set(false);
          this.loadHistory();
        },
        error: (err) => {
          this.error.set(toApiError(err).message);
          this.running.set(false);
        },
      });
  }

  loadRun(id: string): void {
    this.evalApi.getRun(id).subscribe({
      next: (res) => this.result.set(res),
      error: (err) => this.error.set(toApiError(err).message),
    });
  }

  deleteRun(id: string): void {
    this.evalApi.deleteRun(id).subscribe({ next: () => this.loadHistory() });
  }
}
