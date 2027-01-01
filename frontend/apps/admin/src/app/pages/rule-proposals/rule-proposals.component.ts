import { Component, OnInit, inject, signal } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { Router } from '@angular/router';
import { OrgApiService, RuleProposalApiService, toApiError } from '@tpr/shared/api';
import { CategoryDto, RuleProposalResponse, ScopeDto } from '@tpr/shared/types';
import { SafeMarkdownPipe } from '../../pipes/markdown.pipe';

@Component({
  selector: 'app-rule-proposals',
  standalone: true,
  imports: [CommonModule, FormsModule, SafeMarkdownPipe],
  templateUrl: './rule-proposals.component.html',
})
export class RuleProposalsComponent implements OnInit {
  private readonly api = inject(RuleProposalApiService);
  private readonly orgApi = inject(OrgApiService);
  private readonly router = inject(Router);

  readonly loading = signal(true);
  readonly error = signal<string | null>(null);
  readonly notice = signal<string | null>(null);

  readonly stateFilter = signal('OPEN');
  readonly proposals = signal<RuleProposalResponse[]>([]);
  readonly selected = signal<RuleProposalResponse | null>(null);
  readonly categories = signal<CategoryDto[]>([]);
  readonly scopes = signal<ScopeDto[]>([]);

  readonly acceptSlug = signal('');
  readonly acceptTitle = signal('');
  readonly acceptCategoryId = signal('');
  readonly acceptScopeId = signal('');
  readonly dismissReason = signal('');

  ngOnInit(): void {
    this.orgApi.listCategories().subscribe({
      next: (c) => {
        this.categories.set(c);
        if (c.length) this.acceptCategoryId.set(c[0].id);
      },
    });
    this.orgApi.scopes().subscribe({
      next: (s) => {
        this.scopes.set(s);
        const company = s.find((sc) => sc.level === 'COMPANY') ?? s[0];
        if (company) this.acceptScopeId.set(company.id);
      },
    });
    this.loadProposals();
  }

  loadProposals(): void {
    this.loading.set(true);
    this.api.list(this.stateFilter() || undefined).subscribe({
      next: (list) => {
        this.proposals.set(list);
        this.loading.set(false);
        if (list.length > 0) this.selectProposal(list[0]);
        else this.selected.set(null);
      },
      error: (err) => {
        this.error.set(toApiError(err).message);
        this.loading.set(false);
      },
    });
  }

  selectProposal(p: RuleProposalResponse): void {
    this.selected.set(p);
    this.acceptSlug.set(p.suggestedSlug ?? '');
    this.acceptTitle.set(p.title);
    if (p.targetCategoryId) this.acceptCategoryId.set(p.targetCategoryId);
    this.dismissReason.set('');
  }

  accept(): void {
    const p = this.selected();
    if (!p) return;
    this.api
      .accept(p.id, {
        categoryId: this.acceptCategoryId() || undefined,
        scopeId: this.acceptScopeId() || undefined,
        slug: this.acceptSlug().trim() || undefined,
        title: this.acceptTitle().trim() || undefined,
        expectedVersion: p.version,
      })
      .subscribe({
        next: (result) => {
          this.notice.set(
            result.published
              ? `Proposal akzeptiert und Skill „${result.name}“ erstellt.`
              : `Proposal akzeptiert und als ${result.submissionKey} zur Freigabe eingereicht.`,
          );
          this.router.navigate(
            result.published ? ['/admin/skills', result.name] : ['/admin/submissions', result.submissionId],
          );
        },
        error: (err) => this.error.set(toApiError(err).message),
      });
  }

  dismiss(): void {
    const p = this.selected();
    const reason = this.dismissReason().trim();
    if (!p || !reason) {
      this.error.set('Bitte einen Ablehnungsgrund angeben.');
      return;
    }
    this.api.dismiss(p.id, { reason, expectedVersion: p.version }).subscribe({
      next: () => {
        this.notice.set('Proposal abgelehnt.');
        this.loadProposals();
      },
      error: (err) => this.error.set(toApiError(err).message),
    });
  }
}
