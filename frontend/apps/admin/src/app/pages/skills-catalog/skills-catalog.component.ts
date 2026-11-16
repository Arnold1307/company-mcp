import { Component, OnInit, inject, signal } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { ActivatedRoute, Params, Router, RouterModule } from '@angular/router';
import {
  GovernanceOpsApiService,
  InstallationApiService,
  OrgApiService,
  SkillCatalogApiService,
  toApiError,
} from '@tpr/shared/api';
import {
  FacetsDto,
  HubMetricsDto,
  ScopeDto,
  SkillCardDto,
  SkillRecommendationDto,
  TrendDto,
} from '@tpr/shared/types';

@Component({
  selector: 'app-skills-catalog',
  standalone: true,
  imports: [CommonModule, FormsModule, RouterModule],
  templateUrl: './skills-catalog.component.html',
})
export class SkillsCatalogComponent implements OnInit {
  private readonly catalogApi = inject(SkillCatalogApiService);
  private readonly orgApi = inject(OrgApiService);
  private readonly installApi = inject(InstallationApiService);
  private readonly opsApi = inject(GovernanceOpsApiService);
  private readonly route = inject(ActivatedRoute, { optional: true });
  private readonly router = inject(Router, { optional: true });

  readonly loading = signal(true);
  readonly error = signal<string | null>(null);
  readonly notice = signal<string | null>(null);

  readonly skills = signal<SkillCardDto[]>([]);
  readonly total = signal(0);
  readonly facets = signal<FacetsDto | null>(null);
  readonly trends = signal<TrendDto[]>([]);
  readonly metrics = signal<HubMetricsDto | null>(null);
  readonly recommendations = signal<SkillRecommendationDto[]>([]);
  readonly scopes = signal<ScopeDto[]>([]);

  readonly q = signal('');
  readonly selectedCategory = signal<string>('');
  readonly selectedLevel = signal<string>('');
  readonly selectedPlatform = signal<string>('');
  readonly verifiedOnly = signal(false);
  readonly sort = signal('popular');
  readonly page = signal(0);
  readonly installTargetScope = signal('');

  ngOnInit(): void {
    this.hydrateFromQueryParams();
    this.loadMeta();
    this.loadSkills();
  }

  private hydrateFromQueryParams(): void {
    const qp = this.route?.snapshot?.queryParamMap;
    if (!qp) return;
    const qParam = qp.get('q');
    if (qParam !== null) this.q.set(qParam);
    const catParam = qp.get('category');
    if (catParam !== null) this.selectedCategory.set(catParam);
    const lvlParam = qp.get('level');
    if (lvlParam !== null) this.selectedLevel.set(lvlParam);
    const platParam = qp.get('platform');
    if (platParam !== null) this.selectedPlatform.set(platParam);
    const verParam = qp.get('verified');
    if (verParam !== null) this.verifiedOnly.set(verParam === 'true');
    const sortParam = qp.get('sort');
    if (sortParam) this.sort.set(sortParam);
    const pageParam = Number(qp.get('page'));
    if (Number.isInteger(pageParam) && pageParam >= 0) this.page.set(pageParam);
  }

  private syncQueryParams(): void {
    if (!this.router || !this.route) return;
    const queryParams: Params = {
      q: this.q().trim() || null,
      category: this.selectedCategory() || null,
      level: this.selectedLevel() || null,
      platform: this.selectedPlatform() || null,
      verified: this.verifiedOnly() ? 'true' : null,
      sort: this.sort() !== 'popular' ? this.sort() : null,
      page: this.page() > 0 ? String(this.page()) : null,
    };
    void this.router.navigate([], {
      relativeTo: this.route,
      queryParams,
      queryParamsHandling: 'merge',
      replaceUrl: true,
    });
  }

  loadMeta(): void {
    this.orgApi.scopes().subscribe({
      next: (s) => {
        this.scopes.set(s);
        const preferred = s.find((sc) => sc.level === 'PROJECT') ?? s[0];
        if (preferred) this.installTargetScope.set(preferred.key);
      },
    });
    this.catalogApi.facets(this.q() || undefined).subscribe({ next: (f) => this.facets.set(f) });
    this.catalogApi.trends().subscribe({ next: (t) => this.trends.set(t) });
    this.opsApi.metrics().subscribe({ next: (m) => this.metrics.set(m) });
    this.opsApi.recommendations(4).subscribe({ next: (r) => this.recommendations.set(r) });
  }

  loadSkills(): void {
    this.loading.set(true);
    this.error.set(null);
    this.catalogApi
      .search({
        q: this.q() || undefined,
        category: this.selectedCategory() || undefined,
        levels: this.selectedLevel() ? [this.selectedLevel()] : undefined,
        platform: this.selectedPlatform() || undefined,
        verified: this.verifiedOnly() ? true : undefined,
        sort: this.sort(),
        page: this.page(),
        size: 18,
      })
      .subscribe({
        next: (res) => {
          this.skills.set(res.items);
          this.total.set(res.total);
          this.loading.set(false);
        },
        error: (err) => {
          this.error.set(toApiError(err).message);
          this.loading.set(false);
        },
      });
  }

  onSearch(): void {
    this.page.set(0);
    this.syncQueryParams();
    this.loadSkills();
    this.catalogApi.facets(this.q() || undefined).subscribe({ next: (f) => this.facets.set(f) });
  }

  selectCategory(key: string): void {
    this.selectedCategory.set(this.selectedCategory() === key ? '' : key);
    this.page.set(0);
    this.syncQueryParams();
    this.loadSkills();
  }

  toggleLike(skill: SkillCardDto, event: Event): void {
    event.preventDefault();
    event.stopPropagation();
    this.catalogApi.toggleLike(skill.name, skill.scopeKey).subscribe({
      next: (res) => {
        this.skills.update((list) =>
          list.map((s) =>
            s.id === skill.id ? { ...s, likedByMe: res.liked, likeCount: res.likeCount } : s,
          ),
        );
      },
    });
  }

  installQuick(skill: SkillCardDto, event: Event): void {
    event.preventDefault();
    event.stopPropagation();
    const scopeKey = this.installTargetScope();
    if (!scopeKey) return;
    this.installApi.install(scopeKey, skill.id, '^1.0.0').subscribe({
      next: () => this.notice.set(`„${skill.name}“ wurde im Scope ${scopeKey} installiert.`),
      error: (err) => this.error.set(toApiError(err).message),
    });
  }

  prevPage(): void {
    if (this.page() > 0) {
      this.page.update((p) => p - 1);
      this.syncQueryParams();
      this.loadSkills();
    }
  }

  nextPage(): void {
    if ((this.page() + 1) * 18 < this.total()) {
      this.page.update((p) => p + 1);
      this.syncQueryParams();
      this.loadSkills();
    }
  }
}
