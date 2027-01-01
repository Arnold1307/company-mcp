import { Component, OnInit, inject, signal } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { Router } from '@angular/router';
import { DiscoverApiService, OrgApiService, toApiError } from '@tpr/shared/api';
import {
  CategoryDto,
  DiscoverRepoResponse,
  FavoriteSkillResponse,
  RemoteSkillResponse,
  ScopeDto,
} from '@tpr/shared/types';
import { SafeMarkdownPipe } from '../../pipes/markdown.pipe';

@Component({
  selector: 'app-discover',
  standalone: true,
  imports: [CommonModule, FormsModule, SafeMarkdownPipe],
  templateUrl: './discover.component.html',
})
export class DiscoverComponent implements OnInit {
  private readonly api = inject(DiscoverApiService);
  private readonly orgApi = inject(OrgApiService);
  private readonly router = inject(Router);

  readonly loading = signal(true);
  readonly error = signal<string | null>(null);
  readonly notice = signal<string | null>(null);

  readonly repos = signal<DiscoverRepoResponse[]>([]);
  readonly selectedRepo = signal<DiscoverRepoResponse | null>(null);
  readonly remoteSkills = signal<RemoteSkillResponse[]>([]);
  readonly selectedSkillPath = signal<string | null>(null);
  readonly previewContent = signal<string | null>(null);
  readonly favorites = signal<FavoriteSkillResponse[]>([]);
  readonly categories = signal<CategoryDto[]>([]);
  readonly scopes = signal<ScopeDto[]>([]);

  readonly fullName = signal('');
  readonly displayName = signal('');
  readonly description = signal('');
  readonly importCategoryId = signal('');
  readonly importScopeId = signal('');

  ngOnInit(): void {
    this.orgApi.listCategories().subscribe({
      next: (c) => {
        this.categories.set(c);
        if (c.length) this.importCategoryId.set(c[0].id);
      },
    });
    this.orgApi.scopes().subscribe({
      next: (s) => {
        this.scopes.set(s);
        const company = s.find((sc) => sc.level === 'COMPANY') ?? s[0];
        if (company) this.importScopeId.set(company.id);
      },
    });
    this.loadRepos();
    this.api.listFavoriteSkills().subscribe({ next: (f) => this.favorites.set(f) });
  }

  loadRepos(): void {
    this.loading.set(true);
    this.api.listRepos().subscribe({
      next: (list) => {
        this.repos.set(list);
        this.loading.set(false);
        if (list.length && !this.selectedRepo()) {
          this.selectRepo(list[0]);
        }
      },
      error: (err) => {
        this.error.set(toApiError(err).message);
        this.loading.set(false);
      },
    });
  }

  addRepo(): void {
    if (!this.fullName().trim() || !this.displayName().trim()) return;
    this.error.set(null);
    this.api
      .addRepo({
        fullName: this.fullName().trim(),
        displayName: this.displayName().trim(),
        description: this.description().trim() || undefined,
      })
      .subscribe({
        next: (repo) => {
          this.fullName.set('');
          this.displayName.set('');
          this.description.set('');
          this.repos.update((r) => [...r, repo]);
          this.selectRepo(repo);
        },
        error: (err) => this.error.set(toApiError(err).message),
      });
  }

  selectRepo(repo: DiscoverRepoResponse): void {
    this.selectedRepo.set(repo);
    this.selectedSkillPath.set(null);
    this.previewContent.set(null);
    this.api.listRepoSkills(repo.id).subscribe({
      next: (skills) => this.remoteSkills.set(skills),
      error: (err) => {
        this.remoteSkills.set([]);
        this.error.set(toApiError(err).message);
      },
    });
  }

  toggleFavoriteRepo(repo: DiscoverRepoResponse, event: Event): void {
    event.stopPropagation();
    const call = repo.isFavorite ? this.api.unfavoriteRepo(repo.id) : this.api.favoriteRepo(repo.id);
    call.subscribe({
      next: () => this.repos.update((list) => list.map((r) => (r.id === repo.id ? { ...r, isFavorite: !r.isFavorite } : r))),
    });
  }

  previewSkill(skill: RemoteSkillResponse): void {
    const repo = this.selectedRepo();
    if (!repo) return;
    this.selectedSkillPath.set(skill.path);
    this.api.getSkillContent(repo.id, skill.path).subscribe({
      next: (res) => this.previewContent.set(res.content),
      error: (err) => this.error.set(toApiError(err).message),
    });
  }

  importSelected(): void {
    const repo = this.selectedRepo();
    const skillPath = this.selectedSkillPath();
    if (!repo || !skillPath || !this.importCategoryId()) return;
    this.api
      .importSkill({
        repoId: repo.id,
        skillPath,
        categoryId: this.importCategoryId(),
        scopeId: this.importScopeId() || undefined,
      })
      .subscribe({
        next: (result) => {
          this.notice.set(
            result.published
              ? `Skill „${result.name}“ importiert.`
              : `Skill „${result.name}“ als ${result.submissionKey} zur Freigabe eingereicht.`,
          );
          this.router.navigate(
            result.published ? ['/admin/skills', result.name] : ['/admin/submissions', result.submissionId],
          );
        },
        error: (err) => this.error.set(toApiError(err).message),
      });
  }
}
