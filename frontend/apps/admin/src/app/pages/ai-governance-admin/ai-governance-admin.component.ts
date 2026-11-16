import { Component, OnInit, inject, signal } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { GovernanceOpsApiService, OrgApiService, SkillCatalogApiService, toApiError } from '@tpr/shared/api';
import {
  AiRouteDto,
  AiSettingsDto,
  AuditChainStatusDto,
  CategoryDto,
  GovernanceAuditEventDto,
  SearchIndexStatusDto,
  TeamDto,
} from '@tpr/shared/types';

@Component({
  selector: 'app-ai-governance-admin',
  standalone: true,
  imports: [CommonModule, FormsModule],
  templateUrl: './ai-governance-admin.component.html',
})
export class AiGovernanceAdminComponent implements OnInit {
  private readonly opsApi = inject(GovernanceOpsApiService);
  private readonly orgApi = inject(OrgApiService);
  private readonly catalogApi = inject(SkillCatalogApiService);

  readonly activeTab = signal<'ai' | 'audit' | 'org'>('ai');
  readonly error = signal<string | null>(null);
  readonly notice = signal<string | null>(null);

  // AI Settings
  readonly aiSettings = signal<AiSettingsDto | null>(null);
  readonly testResult = signal<string | null>(null);

  // Audit Hash Chain
  readonly auditEvents = signal<GovernanceAuditEventDto[]>([]);
  readonly chainStatus = signal<AuditChainStatusDto | null>(null);
  readonly actionFilter = signal('');

  // Org & Search Index
  readonly teams = signal<TeamDto[]>([]);
  readonly categories = signal<CategoryDto[]>([]);
  readonly searchStatus = signal<SearchIndexStatusDto | null>(null);
  readonly newTeamName = signal('');
  readonly newCatKey = signal('');
  readonly newCatLabel = signal('');

  ngOnInit(): void {
    this.loadAi();
    this.loadAudit();
    this.loadOrg();
  }

  loadAi(): void {
    this.opsApi.aiSettings().subscribe({
      next: (s) => this.aiSettings.set(s),
      error: (err) => this.error.set(toApiError(err).message),
    });
  }

  saveRoute(route: AiRouteDto): void {
    this.opsApi.updateAiRoute(route.purpose, route).subscribe({
      next: () => {
        this.notice.set(`AI-Route für ${route.purpose} gespeichert.`);
        this.loadAi();
      },
      error: (err) => this.error.set(toApiError(err).message),
    });
  }

  testRoute(route: AiRouteDto): void {
    this.opsApi.testAiConnection({ purpose: route.purpose, provider: route.provider, model: route.model }).subscribe({
      next: (res) => this.testResult.set(`${route.purpose}: ${res.ok ? 'OK' : 'Fehler'} (${res.latencyMs} ms) — ${res.message}`),
      error: (err) => this.error.set(toApiError(err).message),
    });
  }

  loadAudit(): void {
    this.opsApi.listAuditEvents(this.actionFilter() || undefined).subscribe({
      next: (list) => this.auditEvents.set(list),
    });
    this.opsApi.verifyAuditChain().subscribe({
      next: (st) => this.chainStatus.set(st),
    });
  }

  verifyChain(): void {
    this.opsApi.verifyAuditChain().subscribe({
      next: (st) => {
        this.chainStatus.set(st);
        this.notice.set(st.valid ? `Hash-Chain intakt (${st.checked} Einträge geprüft).` : `Kette beschädigt ab Seq #${st.firstBrokenSeq}`);
      },
      error: (err) => this.error.set(toApiError(err).message),
    });
  }

  loadOrg(): void {
    this.orgApi.listTeams().subscribe({ next: (t) => this.teams.set(t) });
    this.orgApi.listCategories().subscribe({ next: (c) => this.categories.set(c) });
    this.catalogApi.searchStatus().subscribe({ next: (s) => this.searchStatus.set(s) });
  }

  createTeam(): void {
    if (!this.newTeamName().trim()) return;
    this.orgApi.createTeam({ name: this.newTeamName().trim() }).subscribe({
      next: () => {
        this.newTeamName.set('');
        this.loadOrg();
      },
      error: (err) => this.error.set(toApiError(err).message),
    });
  }

  createCategory(): void {
    if (!this.newCatKey().trim() || !this.newCatLabel().trim()) return;
    this.orgApi.createCategory({ key: this.newCatKey().trim(), label: this.newCatLabel().trim(), chip: true }).subscribe({
      next: () => {
        this.newCatKey.set('');
        this.newCatLabel.set('');
        this.loadOrg();
      },
      error: (err) => this.error.set(toApiError(err).message),
    });
  }

  triggerReindex(): void {
    this.catalogApi.reindex().subscribe({
      next: () => this.notice.set('Semantische Neu-Indexierung gestartet.'),
      error: (err) => this.error.set(toApiError(err).message),
    });
  }
}
