import { Component, OnInit, inject, signal } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { Router } from '@angular/router';
import { OrgApiService, PersonalSkillApiService, toApiError } from '@tpr/shared/api';
import {
  CategoryDto,
  ChatHistoryEntry,
  PersonalSkillResponse,
  PersonalSkillVersionResponse,
  ScopeDto,
  SkillAuditResponse,
  SkillBenchmarkResponse,
  SkillTestResponse,
} from '@tpr/shared/types';
import { SafeMarkdownPipe } from '../../pipes/markdown.pipe';

@Component({
  selector: 'app-my-skills',
  standalone: true,
  imports: [CommonModule, FormsModule, SafeMarkdownPipe],
  templateUrl: './my-skills.component.html',
})
export class MySkillsComponent implements OnInit {
  private readonly api = inject(PersonalSkillApiService);
  private readonly orgApi = inject(OrgApiService);
  private readonly router = inject(Router);

  readonly loading = signal(true);
  readonly error = signal<string | null>(null);
  readonly notice = signal<string | null>(null);

  readonly skills = signal<PersonalSkillResponse[]>([]);
  readonly selectedId = signal<string | null>(null);
  readonly versions = signal<PersonalSkillVersionResponse[]>([]);
  readonly categories = signal<CategoryDto[]>([]);
  readonly scopes = signal<ScopeDto[]>([]);

  readonly rightTab = signal<'editor' | 'chat' | 'quality' | 'versions' | 'promote'>('editor');

  // Editor form
  readonly name = signal('');
  readonly description = signal('');
  readonly triggerContext = signal('');
  readonly contentMarkdown = signal('');
  readonly saving = signal(false);

  // AI Creator Chat
  readonly chatHistory = signal<ChatHistoryEntry[]>([]);
  readonly chatInput = signal('');
  readonly chatting = signal(false);

  // Quality Studio
  readonly auditResult = signal<SkillAuditResponse | null>(null);
  readonly testPrompt = signal('');
  readonly testResult = signal<SkillTestResponse | null>(null);
  readonly benchmarkResult = signal<SkillBenchmarkResponse | null>(null);
  readonly runningQuality = signal(false);

  // Publish to team
  readonly pubCategoryId = signal('');
  readonly pubScopeId = signal('');
  readonly pubSlug = signal('');
  readonly pubTitle = signal('');
  readonly pubDescription = signal('');

  ngOnInit(): void {
    this.orgApi.listCategories().subscribe({
      next: (c) => {
        this.categories.set(c);
        if (c.length) this.pubCategoryId.set(c[0].id);
      },
    });
    this.orgApi.scopes().subscribe({
      next: (s) => {
        this.scopes.set(s);
        const proj = s.find((sc) => sc.level === 'PROJECT') ?? s[0];
        if (proj) this.pubScopeId.set(proj.id);
      },
    });
    this.loadSkills();
  }

  loadSkills(): void {
    this.loading.set(true);
    this.api.listMine().subscribe({
      next: (list) => {
        this.skills.set(list);
        this.loading.set(false);
        if (list.length > 0 && !this.selectedId()) {
          this.selectSkill(list[0]);
        }
      },
      error: (err) => {
        this.error.set(toApiError(err).message);
        this.loading.set(false);
      },
    });
  }

  startNew(): void {
    this.selectedId.set(null);
    this.name.set('');
    this.description.set('');
    this.triggerContext.set('');
    this.contentMarkdown.set('---\nname: mein-skill\ndescription: "Beschreibung für AI Agents"\n---\n\n# Regeln\n- ...');
    this.versions.set([]);
    this.auditResult.set(null);
    this.testResult.set(null);
    this.benchmarkResult.set(null);
    this.rightTab.set('editor');
  }

  selectSkill(skill: PersonalSkillResponse): void {
    this.selectedId.set(skill.id);
    this.name.set(skill.name);
    this.description.set(skill.description);
    this.triggerContext.set(skill.triggerContext ?? '');
    this.contentMarkdown.set(skill.contentMarkdown);
    this.pubSlug.set(
      skill.publishedSkillSlug ||
        skill.name
          .toLowerCase()
          .replace(/[^a-z0-9]+/g, '-')
          .replace(/^-+|-+$/g, ''),
    );
    this.pubTitle.set(skill.name);
    this.pubDescription.set(skill.description);
    this.api.listVersions(skill.id).subscribe({ next: (v) => this.versions.set(v) });
  }

  save(): void {
    if (!this.name().trim() || this.description().trim().length < 10 || !this.contentMarkdown().trim()) {
      this.error.set('Name, Beschreibung (>= 10 Zeichen) und Markdown sind erforderlich.');
      return;
    }
    this.saving.set(true);
    this.error.set(null);
    const payload = {
      name: this.name().trim(),
      description: this.description().trim(),
      triggerContext: this.triggerContext().trim(),
      contentMarkdown: this.contentMarkdown(),
    };
    const id = this.selectedId();
    const obs = id ? this.api.update(id, payload) : this.api.save(payload);
    obs.subscribe({
      next: (saved) => {
        this.saving.set(false);
        this.notice.set(`Personal Skill „${saved.name}“ gespeichert (v${saved.latestVersionNumber}).`);
        this.selectedId.set(saved.id);
        this.loadSkills();
        this.api.listVersions(saved.id).subscribe({ next: (v) => this.versions.set(v) });
      },
      error: (err) => {
        this.saving.set(false);
        this.error.set(toApiError(err).message);
      },
    });
  }

  deleteSelected(): void {
    const id = this.selectedId();
    if (!id) return;
    this.api.delete(id).subscribe({
      next: () => {
        this.notice.set('Personal Skill gelöscht.');
        this.startNew();
        this.loadSkills();
      },
      error: (err) => this.error.set(toApiError(err).message),
    });
  }

  activateVersion(verNum: number): void {
    const id = this.selectedId();
    if (!id) return;
    this.api.activateVersion(id, verNum).subscribe({
      next: (s) => {
        this.selectSkill(s);
        this.notice.set(`Version ${verNum} aktiviert.`);
      },
      error: (err) => this.error.set(toApiError(err).message),
    });
  }

  sendChat(): void {
    const msg = this.chatInput().trim();
    if (!msg) return;
    this.chatting.set(true);
    const history = this.chatHistory();
    this.chatHistory.set([...history, { role: 'user', content: msg }]);
    this.chatInput.set('');
    this.api.chat({ message: msg, history }).subscribe({
      next: (res) => {
        this.chatting.set(false);
        this.chatHistory.update((h) => [...h, { role: 'assistant', content: res.reply }]);
        if (res.draft) {
          this.name.set(res.draft.name || this.name());
          this.description.set(res.draft.description || this.description());
          this.triggerContext.set(res.draft.triggerContext || this.triggerContext());
          this.contentMarkdown.set(res.draft.contentMarkdown || this.contentMarkdown());
          this.notice.set('AI-Entwurf in Editor übernommen.');
        }
      },
      error: (err) => {
        this.chatting.set(false);
        this.error.set(toApiError(err).message);
      },
    });
  }

  runAudit(): void {
    this.runningQuality.set(true);
    this.api
      .audit({
        name: this.name(),
        description: this.description(),
        triggerContext: this.triggerContext(),
        contentMarkdown: this.contentMarkdown(),
      })
      .subscribe({
        next: (r) => {
          this.auditResult.set(r);
          this.runningQuality.set(false);
        },
        error: (err) => {
          this.error.set(toApiError(err).message);
          this.runningQuality.set(false);
        },
      });
  }

  applyImproved(): void {
    const improved = this.auditResult()?.improvedContentMarkdown;
    if (improved) {
      this.contentMarkdown.set(improved);
      this.notice.set('Verbessertes Markdown übernommen.');
    }
  }

  runTest(): void {
    if (!this.testPrompt().trim()) return;
    this.runningQuality.set(true);
    this.api
      .test({
        name: this.name(),
        description: this.description(),
        triggerContext: this.triggerContext(),
        contentMarkdown: this.contentMarkdown(),
        testPrompt: this.testPrompt().trim(),
      })
      .subscribe({
        next: (r) => {
          this.testResult.set(r);
          this.runningQuality.set(false);
        },
        error: (err) => {
          this.error.set(toApiError(err).message);
          this.runningQuality.set(false);
        },
      });
  }

  runBenchmark(): void {
    this.runningQuality.set(true);
    this.api
      .benchmark({
        name: this.name(),
        description: this.description(),
        triggerContext: this.triggerContext(),
        contentMarkdown: this.contentMarkdown(),
      })
      .subscribe({
        next: (r) => {
          this.benchmarkResult.set(r);
          this.runningQuality.set(false);
        },
        error: (err) => {
          this.error.set(toApiError(err).message);
          this.runningQuality.set(false);
        },
      });
  }

  publishToTeam(): void {
    const id = this.selectedId();
    if (!id) return;
    this.api
      .publishToTeam(id, {
        categoryId: this.pubCategoryId(),
        scopeId: this.pubScopeId() || undefined,
        slug: this.pubSlug().trim(),
        title: this.pubTitle().trim(),
        description: this.pubDescription().trim(),
      })
      .subscribe({
        next: (skill) => {
          if (skill.submissionId) {
            this.notice.set('Zur Freigabe eingereicht. Veröffentlicht wird der Skill nach der Freigabe durch eine zweite Person.');
            this.router.navigate(['/admin/submissions', skill.submissionId]);
            return;
          }
          this.notice.set(`Veröffentlicht als „${this.pubSlug()}“.`);
          this.router.navigate(['/admin/skills', this.pubSlug().trim()]);
        },
        error: (err) => this.error.set(toApiError(err).message),
      });
  }

  exportZip(): void {
    const id = this.selectedId();
    if (!id) return;
    this.api.exportZip(id).subscribe({
      next: (blob) => {
        const url = URL.createObjectURL(blob);
        const a = document.createElement('a');
        a.href = url;
        a.download = `${this.name() || 'personal-skill'}.zip`;
        a.click();
        URL.revokeObjectURL(url);
      },
      error: (err) => this.error.set(toApiError(err).message),
    });
  }
}
