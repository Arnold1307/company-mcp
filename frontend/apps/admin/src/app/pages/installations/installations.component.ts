import { Component, OnInit, inject, signal } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { RouterModule } from '@angular/router';
import { InstallationApiService, OrgApiService, toApiError } from '@tpr/shared/api';
import {
  ContextBudgetDto,
  InstalledSkillDto,
  ManifestPreviewDto,
  McpConfigDto,
  ProjectUpdatesDto,
  ScopeDto,
} from '@tpr/shared/types';

@Component({
  selector: 'app-installations',
  standalone: true,
  imports: [CommonModule, FormsModule, RouterModule],
  templateUrl: './installations.component.html',
})
export class InstallationsComponent implements OnInit {
  private readonly installApi = inject(InstallationApiService);
  private readonly orgApi = inject(OrgApiService);

  readonly loading = signal(true);
  readonly error = signal<string | null>(null);
  readonly notice = signal<string | null>(null);

  readonly scopes = signal<ScopeDto[]>([]);
  readonly scopeKey = signal('');
  readonly activeTab = signal<'installed' | 'budget' | 'manifest' | 'mcp'>('installed');

  readonly installations = signal<InstalledSkillDto[]>([]);
  readonly updates = signal<ProjectUpdatesDto | null>(null);
  readonly budget = signal<ContextBudgetDto | null>(null);
  readonly manifest = signal<ManifestPreviewDto | null>(null);
  readonly mcpConfig = signal<McpConfigDto | null>(null);
  readonly confirmUninstallId = signal<string | null>(null);

  ngOnInit(): void {
    this.orgApi.scopes().subscribe({
      next: (s) => {
        this.scopes.set(s);
        const preferred = s.find((sc) => sc.level === 'PROJECT') ?? s[0];
        if (preferred) {
          this.scopeKey.set(preferred.key);
          this.loadScopeData();
        } else {
          this.loading.set(false);
        }
      },
      error: (err) => {
        this.error.set(toApiError(err).message);
        this.loading.set(false);
      },
    });
  }

  onScopeChange(key: string): void {
    this.scopeKey.set(key);
    this.confirmUninstallId.set(null);
    this.loadScopeData();
  }

  loadScopeData(): void {
    const key = this.scopeKey();
    if (!key) return;
    this.loading.set(true);
    this.error.set(null);
    this.installApi.list(key).subscribe({
      next: (list) => {
        this.installations.set(list);
        this.loading.set(false);
      },
      error: (err) => {
        this.error.set(toApiError(err).message);
        this.loading.set(false);
      },
    });
    this.installApi.updates(key).subscribe({ next: (u) => this.updates.set(u) });
    this.installApi.contextBudget(key).subscribe({ next: (b) => this.budget.set(b) });
    this.installApi.manifest(key).subscribe({ next: (m) => this.manifest.set(m) });
    this.installApi.mcpConfig(key).subscribe({ next: (c) => this.mcpConfig.set(c) });
  }

  updateRange(inst: InstalledSkillDto, range: string): void {
    this.installApi.updateRange(inst.id, range).subscribe({
      next: () => {
        this.notice.set(`Version Range für „${inst.skillName}“ aktualisiert.`);
        this.loadScopeData();
      },
      error: (err) => this.error.set(toApiError(err).message),
    });
  }

  upgradeSingle(inst: InstalledSkillDto): void {
    this.installApi.upgradeSingle(inst.id).subscribe({
      next: () => {
        this.notice.set(`„${inst.skillName}“ aktualisiert.`);
        this.loadScopeData();
      },
      error: (err) => this.error.set(toApiError(err).message),
    });
  }

  upgradeAll(): void {
    this.installApi.upgradeAll(this.scopeKey()).subscribe({
      next: () => {
        this.notice.set('Alle kompatiblen Updates installiert.');
        this.loadScopeData();
      },
      error: (err) => this.error.set(toApiError(err).message),
    });
  }

  uninstall(inst: InstalledSkillDto): void {
    this.installApi.uninstall(inst.id).subscribe({
      next: () => {
        this.confirmUninstallId.set(null);
        this.notice.set(`„${inst.skillName}“ entfernt.`);
        this.loadScopeData();
      },
      error: (err) => this.error.set(toApiError(err).message),
    });
  }

  copyText(text: string): void {
    navigator.clipboard?.writeText(text);
    this.notice.set('In Zwischenablage kopiert.');
  }
}
