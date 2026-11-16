import { Component, OnInit, inject, signal } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { ActivatedRoute, Router, RouterModule } from '@angular/router';
import {
  InstallationApiService,
  OrgApiService,
  PersonalSkillApiService,
  SkillCatalogApiService,
  SubmissionApiService,
  toApiError,
} from '@tpr/shared/api';
import {
  CommentDto,
  DiffDto,
  ImpactAnalysisDto,
  RatingDto,
  RatingSummaryDto,
  ScopeDto,
  SkillDetailDto,
  SkillExecutionResultDto,
  UsageSeriesDto,
} from '@tpr/shared/types';
import { SafeMarkdownPipe } from '../../pipes/markdown.pipe';

@Component({
  selector: 'app-skill-detail',
  standalone: true,
  imports: [CommonModule, FormsModule, RouterModule, SafeMarkdownPipe],
  templateUrl: './skill-detail.component.html',
})
export class SkillDetailComponent implements OnInit {
  private readonly route = inject(ActivatedRoute);
  private readonly router = inject(Router);
  private readonly catalogApi = inject(SkillCatalogApiService);
  private readonly personalApi = inject(PersonalSkillApiService);
  private readonly installApi = inject(InstallationApiService);
  private readonly submissionApi = inject(SubmissionApiService);
  private readonly orgApi = inject(OrgApiService);

  readonly loading = signal(true);
  readonly error = signal<string | null>(null);
  readonly notice = signal<string | null>(null);

  readonly skill = signal<SkillDetailDto | null>(null);
  readonly activeTab = signal<'overview' | 'files' | 'diff' | 'usage' | 'reviews'>('overview');
  readonly scopes = signal<ScopeDto[]>([]);
  readonly installScope = signal('');
  readonly installRange = signal('^1.0.0');

  // Diff
  readonly diffFrom = signal('');
  readonly diffTo = signal('');
  readonly diffResult = signal<DiffDto | null>(null);

  // Usage & Impact
  readonly usage = signal<UsageSeriesDto | null>(null);
  readonly impact = signal<ImpactAnalysisDto | null>(null);
  readonly revokeReason = signal('');
  readonly revokeFixedBy = signal('');
  readonly confirmRevoke = signal(false);

  // Execution
  readonly execResult = signal<SkillExecutionResultDto | null>(null);
  readonly executing = signal(false);

  // Social
  readonly comments = signal<CommentDto[]>([]);
  readonly newComment = signal('');
  readonly ratings = signal<RatingDto[]>([]);
  readonly ratingSummary = signal<RatingSummaryDto | null>(null);
  readonly myStars = signal(5);
  readonly myReviewComment = signal('');
  readonly myAnonymous = signal(false);
  readonly issueText = signal('');

  private skillName = '';
  private scopeParam: string | undefined;

  ngOnInit(): void {
    this.orgApi.scopes().subscribe({
      next: (s) => {
        this.scopes.set(s);
        const preferred = s.find((sc) => sc.level === 'PROJECT') ?? s[0];
        if (preferred) this.installScope.set(preferred.key);
      },
    });
    this.route.paramMap.subscribe((params) => {
      this.skillName = params.get('name') ?? '';
      this.scopeParam = this.route.snapshot.queryParamMap.get('scope') ?? undefined;
      this.loadDetail();
    });
  }

  loadDetail(version?: string): void {
    if (!this.skillName) return;
    this.loading.set(true);
    this.error.set(null);
    this.catalogApi.detail(this.skillName, this.scopeParam, version).subscribe({
      next: (d) => {
        this.skill.set(d);
        this.loading.set(false);
        if (d.versions.length >= 2) {
          this.diffFrom.set(d.versions[d.versions.length - 1].version);
          this.diffTo.set(d.versions[0].version);
        }
        this.loadSocial(d);
      },
      error: (err) => {
        this.error.set(toApiError(err).message);
        this.loading.set(false);
      },
    });
  }

  private loadSocial(d: SkillDetailDto): void {
    this.catalogApi.listComments(d.name, d.scopeKey).subscribe({ next: (c) => this.comments.set(c) });
    this.catalogApi.listRatings(d.name, d.scopeKey).subscribe({ next: (r) => this.ratings.set(r.items) });
    this.catalogApi.ratingSummary(d.name, d.scopeKey).subscribe({ next: (s) => this.ratingSummary.set(s) });
  }

  setTab(tab: 'overview' | 'files' | 'diff' | 'usage' | 'reviews'): void {
    this.activeTab.set(tab);
    const d = this.skill();
    if (!d) return;
    if (tab === 'usage') {
      this.catalogApi.usage(d.name, 8, d.scopeKey).subscribe({ next: (u) => this.usage.set(u) });
      const activeVer = d.versions.find((v) => v.version === d.selectedVersion) ?? d.versions[0];
      if (activeVer) {
        this.submissionApi.impact(activeVer.id).subscribe({ next: (imp) => this.impact.set(imp) });
      }
    } else if (tab === 'diff' && this.diffFrom() && this.diffTo()) {
      this.loadDiff();
    }
  }

  loadDiff(): void {
    const d = this.skill();
    if (!d || !this.diffFrom() || !this.diffTo()) return;
    this.catalogApi.diff(d.name, this.diffFrom(), this.diffTo(), d.scopeKey).subscribe({
      next: (res) => this.diffResult.set(res),
      error: (err) => this.error.set(toApiError(err).message),
    });
  }

  toggleLike(): void {
    const d = this.skill();
    if (!d) return;
    this.catalogApi.toggleLike(d.name, d.scopeKey).subscribe({
      next: (res) => this.skill.set({ ...d, likedByMe: res.liked, likeCount: res.likeCount }),
    });
  }

  toggleWatch(): void {
    const d = this.skill();
    if (!d) return;
    const call = d.watchedByMe
      ? this.catalogApi.unwatch(d.name, d.scopeKey)
      : this.catalogApi.watch(d.name, d.scopeKey);
    call.subscribe({ next: () => this.skill.set({ ...d, watchedByMe: !d.watchedByMe }) });
  }

  install(): void {
    const d = this.skill();
    if (!d || !this.installScope()) return;
    this.installApi.install(this.installScope(), d.id, this.installRange()).subscribe({
      next: () => this.notice.set(`Installiert in Scope „${this.installScope()}“ (${this.installRange()}).`),
      error: (err) => this.error.set(toApiError(err).message),
    });
  }

  forkToPersonal(): void {
    const d = this.skill();
    if (!d) return;
    this.personalApi.forkFromCatalog(d.id).subscribe({
      next: () => this.router.navigateByUrl('/admin/my-skills'),
      error: (err) => this.error.set(toApiError(err).message),
    });
  }

  exportZip(): void {
    const d = this.skill();
    if (!d) return;
    this.catalogApi.exportZip(d.name, d.scopeKey, d.selectedVersion).subscribe({
      next: (blob) => {
        const url = URL.createObjectURL(blob);
        const a = document.createElement('a');
        a.href = url;
        a.download = `${d.name}-${d.selectedVersion}.zip`;
        a.click();
        URL.revokeObjectURL(url);
      },
      error: (err) => this.error.set(toApiError(err).message),
    });
  }

  executeDemo(): void {
    const d = this.skill();
    if (!d) return;
    this.executing.set(true);
    this.catalogApi.execute(d.id, this.installScope() || d.scopeKey, { mode: 'dry-run' }).subscribe({
      next: (res) => {
        this.execResult.set(res);
        this.executing.set(false);
      },
      error: (err) => {
        this.error.set(toApiError(err).message);
        this.executing.set(false);
      },
    });
  }

  addComment(): void {
    const d = this.skill();
    const text = this.newComment().trim();
    if (!d || !text) return;
    this.catalogApi.addComment(d.name, text, d.scopeKey).subscribe({
      next: (c) => {
        this.comments.update((list) => [c, ...list]);
        this.newComment.set('');
      },
      error: (err) => this.error.set(toApiError(err).message),
    });
  }

  submitRating(): void {
    const d = this.skill();
    if (!d) return;
    this.catalogApi
      .rate(
        d.name,
        {
          stars: this.myStars(),
          comment: this.myReviewComment().trim() || undefined,
          anonymous: this.myAnonymous(),
          version: d.selectedVersion,
        },
        d.scopeKey,
      )
      .subscribe({
        next: () => {
          this.notice.set('Bewertung gespeichert.');
          this.loadSocial(d);
        },
        error: (err) => this.error.set(toApiError(err).message),
      });
  }

  reportIssue(): void {
    const d = this.skill();
    const text = this.issueText().trim();
    if (!d || !text) return;
    this.catalogApi.reportIssue(d.name, text, d.scopeKey).subscribe({
      next: () => {
        this.issueText.set('');
        this.notice.set('Problem an Maintainer/Kuratoren gemeldet.');
      },
      error: (err) => this.error.set(toApiError(err).message),
    });
  }

  revokeSelectedVersion(): void {
    const d = this.skill();
    const reason = this.revokeReason().trim();
    if (!d || !reason) {
      this.error.set('Bitte einen Widerrufsgrund angeben.');
      return;
    }
    if (!this.confirmRevoke()) {
      this.confirmRevoke.set(true);
      return;
    }
    const ver = d.versions.find((v) => v.version === d.selectedVersion) ?? d.versions[0];
    if (!ver) return;
    this.confirmRevoke.set(false);
    this.submissionApi.revoke(ver.id, reason, this.revokeFixedBy().trim() || undefined).subscribe({
      next: () => {
        this.notice.set(`Version ${ver.version} wurde widerrufen.`);
        this.revokeReason.set('');
        this.loadDetail();
      },
      error: (err) => this.error.set(toApiError(err).message),
    });
  }

  cancelRevoke(): void {
    this.confirmRevoke.set(false);
  }
}
