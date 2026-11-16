import { Component, OnDestroy, OnInit, inject, signal } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { ActivatedRoute, RouterModule } from '@angular/router';
import { Subscription } from 'rxjs';
import { OrgApiService, SubmissionApiService, toApiError } from '@tpr/shared/api';
import {
  ApprovalStatusDto,
  CategoryDto,
  CheckRunDto,
  LiveValidationDto,
  QualityScoreDto,
  ReviewCommentDto,
  ScopeDto,
  SubmissionDiffDto,
  SubmissionDto,
  SubmissionKind,
} from '@tpr/shared/types';

@Component({
  selector: 'app-submissions',
  standalone: true,
  imports: [CommonModule, FormsModule, RouterModule],
  templateUrl: './submissions.component.html',
})
export class SubmissionsComponent implements OnInit, OnDestroy {
  private readonly api = inject(SubmissionApiService);
  private readonly orgApi = inject(OrgApiService);
  private readonly route = inject(ActivatedRoute);

  readonly loading = signal(true);
  readonly error = signal<string | null>(null);
  readonly notice = signal<string | null>(null);

  readonly mode = signal<'queue' | 'mine' | 'new'>('queue');
  readonly stateFilter = signal('');
  readonly submissions = signal<SubmissionDto[]>([]);
  readonly selected = signal<SubmissionDto | null>(null);

  readonly categories = signal<CategoryDto[]>([]);
  readonly scopes = signal<ScopeDto[]>([]);

  // Detail workspace state
  readonly checks = signal<CheckRunDto[]>([]);
  readonly score = signal<QualityScoreDto | null>(null);
  readonly diff = signal<SubmissionDiffDto | null>(null);
  readonly approvals = signal<ApprovalStatusDto | null>(null);
  readonly comments = signal<ReviewCommentDto[]>([]);
  readonly detailTab = signal<'checks' | 'diff' | 'files' | 'release'>('checks');

  // Review / Publish actions
  readonly decisionComment = signal('');
  readonly newCommentPath = signal('SKILL.md');
  readonly newCommentText = signal('');
  readonly evalDatasetVersion = signal('eval-suite-v1');
  readonly confirmWithdraw = signal(false);

  // Wizard state
  readonly wizKind = signal<SubmissionKind>('NEW');
  readonly wizSkillName = signal('');
  readonly wizScopeId = signal('');
  readonly wizCategoryId = signal('');
  readonly wizVersion = signal('1.0.0');
  readonly wizSkillMd = signal(
    '---\nname: mein-neuer-skill\ndescription: "Praxisnahe Leitlinien und Regeln für Coding-Agents."\nlicense: MIT\n---\n\n# Leitlinien\n1. Verwende saubere Architektur.\n',
  );
  readonly wizChangelog = signal('Initial governance submission');
  readonly aiRole = signal('Backend Developer');
  readonly aiDescription = signal('');
  readonly liveValidation = signal<LiveValidationDto | null>(null);

  private sseSub: Subscription | null = null;

  private routeSub: Subscription | null = null;
  private routeTargetId: string | null = null;

  ngOnInit(): void {
    this.orgApi.listCategories().subscribe({
      next: (c) => {
        this.categories.set(c);
        if (c.length) this.wizCategoryId.set(c[0].id);
      },
    });
    this.orgApi.scopes().subscribe({
      next: (s) => {
        this.scopes.set(s);
        const proj = s.find((sc) => sc.level === 'PROJECT') ?? s[0];
        if (proj) this.wizScopeId.set(proj.id);
      },
    });
    this.routeSub = this.route.paramMap.subscribe((params) => {
      const id = params.get('id');
      this.routeTargetId = id;
      if (id && this.submissions().length > 0) {
        const match = this.submissions().find((s) => s.id === id);
        if (match) {
          this.selectSubmission(match);
          return;
        }
      }
      this.loadList();
    });
  }

  ngOnDestroy(): void {
    this.sseSub?.unsubscribe();
    this.routeSub?.unsubscribe();
  }

  setMode(m: 'queue' | 'mine' | 'new'): void {
    this.mode.set(m);
    if (m !== 'new') {
      this.loadList();
    }
  }

  loadList(): void {
    this.loading.set(true);
    this.error.set(null);
    this.api.list(this.stateFilter() || undefined, this.mode() === 'mine').subscribe({
      next: (list) => {
        this.submissions.set(list);
        this.loading.set(false);
        const routeId = this.routeTargetId ?? this.route.snapshot.paramMap.get('id');
        const target = (routeId && list.find((s) => s.id === routeId)) || list[0] || null;
        if (target) this.selectSubmission(target);
        else if (routeId) {
          this.api.get(routeId).subscribe({
            next: (sub) => this.selectSubmission(sub),
            error: () => this.selected.set(null),
          });
        } else {
          this.selected.set(null);
        }
      },
      error: (err) => {
        this.error.set(toApiError(err).message);
        this.loading.set(false);
      },
    });
  }

  selectSubmission(sub: SubmissionDto): void {
    this.confirmWithdraw.set(false);
    this.selected.set(sub);
    this.refreshSelected(sub.id);
    this.connectSse(sub.id);
  }

  private refreshSelected(id: string): void {
    this.api.get(id).subscribe({ next: (s) => this.selected.set(s) });
    this.api.checks(id).subscribe({ next: (c) => this.checks.set(c) });
    this.api.score(id).subscribe({ next: (sc) => this.score.set(sc) });
    this.api.approvals(id).subscribe({ next: (a) => this.approvals.set(a) });
    this.api.diff(id).subscribe({ next: (d) => this.diff.set(d) });
    this.api.comments(id).subscribe({ next: (c) => this.comments.set(c) });
  }

  private connectSse(id: string): void {
    this.sseSub?.unsubscribe();
    this.sseSub = this.api.streamEvents(id).subscribe({
      next: () => this.refreshSelected(id),
      error: () => {
        // SSE auto-closes when submission transitions out of active check run
      },
    });
  }

  generateAiDraft(): void {
    if (!this.wizSkillName().trim() || !this.aiDescription().trim()) {
      this.error.set('Für den AI-Entwurf bitte Skill-Name (Slug) und Beschreibung ausfüllen.');
      return;
    }
    this.error.set(null);
    this.api
      .draftAi({
        name: this.wizSkillName().trim(),
        role: this.aiRole().trim() || 'Developer',
        category: this.categories().find((c) => c.id === this.wizCategoryId())?.key ?? 'backend',
        description: this.aiDescription().trim(),
      })
      .subscribe({
        next: (res) => {
          this.wizSkillMd.set(res.skillMd);
          this.wizChangelog.set(res.changelog);
          this.notice.set('AI-Entwurf generiert.');
        },
        error: (err) => this.error.set(toApiError(err).message),
      });
  }

  validateDraft(): void {
    const name = this.wizSkillName().trim() || 'draft-skill';
    this.api.validateLive(name, { 'SKILL.md': this.wizSkillMd(), 'CHANGELOG.md': this.wizChangelog() }).subscribe({
      next: (res) => this.liveValidation.set(res),
      error: (err) => this.error.set(toApiError(err).message),
    });
  }

  createAndSubmit(submitImmediately: boolean): void {
    if (!this.wizSkillName().trim() || !this.wizScopeId()) {
      this.error.set('Skill-Name und Ziel-Scope sind Pflichtfelder.');
      return;
    }
    this.error.set(null);
    this.api
      .create({
        kind: this.wizKind(),
        skillName: this.wizSkillName().trim(),
        targetScopeId: this.wizScopeId(),
        categoryId: this.wizCategoryId() || null,
        proposedVersion: this.wizVersion().trim() || '1.0.0',
        files: {
          'SKILL.md': this.wizSkillMd(),
          'CHANGELOG.md': this.wizChangelog(),
        },
      })
      .subscribe({
        next: (created) => {
          if (submitImmediately) {
            this.api.submit(created.id).subscribe({
              next: (submitted) => {
                this.notice.set(`Submission ${submitted.key} eingereicht (Quality Checks gestartet).`);
                this.mode.set('queue');
                this.loadList();
                this.selectSubmission(submitted);
              },
              error: (err) => this.error.set(toApiError(err).message),
            });
          } else {
            this.notice.set(`Draft ${created.key} gespeichert.`);
            this.mode.set('queue');
            this.loadList();
            this.selectSubmission(created);
          }
        },
        error: (err) => this.error.set(toApiError(err).message),
      });
  }

  submitDraft(sub: SubmissionDto): void {
    this.error.set(null);
    this.api.submit(sub.id).subscribe({
      next: (updated) => {
        this.notice.set(`Submission ${updated.key} eingereicht.`);
        this.selectSubmission(updated);
      },
      error: (err) => this.error.set(toApiError(err).message),
    });
  }

  withdraw(sub: SubmissionDto): void {
    if (!this.confirmWithdraw()) {
      this.confirmWithdraw.set(true);
      return;
    }
    this.confirmWithdraw.set(false);
    this.error.set(null);
    this.api.withdraw(sub.id).subscribe({
      next: () => {
        this.notice.set(`Submission ${sub.key} zurückgezogen.`);
        this.loadList();
      },
      error: (err) => this.error.set(toApiError(err).message),
    });
  }

  cancelWithdraw(): void {
    this.confirmWithdraw.set(false);
  }

  decide(decision: 'APPROVE' | 'REQUEST_CHANGES' | 'REJECT'): void {
    const sub = this.selected();
    if (!sub) return;
    this.error.set(null);
    this.api
      .decide(sub.id, {
        decision,
        comment: this.decisionComment().trim() || undefined,
      })
      .subscribe({
        next: () => {
          this.decisionComment.set('');
          this.notice.set(`Entscheidung ${decision} gespeichert.`);
          this.refreshSelected(sub.id);
          this.loadList();
        },
        error: (err) => this.error.set(toApiError(err).message),
      });
  }

  addComment(): void {
    const sub = this.selected();
    if (!sub || !this.newCommentText().trim()) return;
    this.error.set(null);
    this.api
      .addComment(sub.id, {
        path: this.newCommentPath().trim() || 'SKILL.md',
        text: this.newCommentText().trim(),
      })
      .subscribe({
        next: () => {
          this.newCommentText.set('');
          this.refreshSelected(sub.id);
        },
        error: (err) => this.error.set(toApiError(err).message),
      });
  }

  resolveComment(commentId: string): void {
    const sub = this.selected();
    if (!sub) return;
    this.api.resolveComment(sub.id, commentId).subscribe({
      next: () => this.refreshSelected(sub.id),
    });
  }

  recordAttestation(): void {
    const sub = this.selected();
    if (!sub) return;
    this.error.set(null);
    this.api.recordEvalAttestation(sub.id, this.evalDatasetVersion().trim() || 'eval-v1', true).subscribe({
      next: (res) => this.notice.set(`Eval-Attestation gespeichert (${res.datasetVersion}, SHA ${res.contentSha256.slice(0, 12)}…).`),
      error: (err) => this.error.set(toApiError(err).message),
    });
  }

  publishRelease(): void {
    const sub = this.selected();
    if (!sub) return;
    this.error.set(null);
    this.api.publish(sub.id).subscribe({
      next: (res) => {
        this.notice.set(`Release v${res.version} veröffentlicht & mit MCP-Katalog synchronisiert (TPR Item ${res.tprItemId}).`);
        this.refreshSelected(sub.id);
        this.loadList();
      },
      error: (err) => this.error.set(toApiError(err).message),
    });
  }
}
