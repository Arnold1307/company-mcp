import { Injectable, inject } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { Observable } from 'rxjs';
import {
  ContextBudgetDto,
  InstalledSkillDto,
  ManifestPreviewDto,
  McpConfigDto,
  ProjectUpdatesDto,
} from '@tpr/shared/types';
import { API_CONFIG } from '../api.config';

@Injectable({ providedIn: 'root' })
export class InstallationApiService {
  private readonly http = inject(HttpClient);
  private readonly config = inject(API_CONFIG);

  private get base(): string {
    return this.config.backendUrl;
  }

  list(scopeKey: string): Observable<InstalledSkillDto[]> {
    return this.http.get<InstalledSkillDto[]>(`${this.base}/api/v1/scopes/${encodeURIComponent(scopeKey)}/installations`);
  }

  install(scopeKey: string, skillId: string, versionRange?: string): Observable<InstalledSkillDto> {
    return this.http.post<InstalledSkillDto>(`${this.base}/api/v1/scopes/${encodeURIComponent(scopeKey)}/installations`, {
      skillId,
      versionRange: versionRange || '^1.0.0',
    });
  }

  updateRange(id: string, versionRange: string): Observable<InstalledSkillDto> {
    return this.http.patch<InstalledSkillDto>(`${this.base}/api/v1/installations/${id}`, { versionRange });
  }

  uninstall(id: string): Observable<void> {
    return this.http.delete<void>(`${this.base}/api/v1/installations/${id}`);
  }

  updates(scopeKey: string): Observable<ProjectUpdatesDto> {
    return this.http.get<ProjectUpdatesDto>(`${this.base}/api/v1/scopes/${encodeURIComponent(scopeKey)}/updates`);
  }

  upgradeSingle(id: string): Observable<InstalledSkillDto> {
    return this.http.post<InstalledSkillDto>(`${this.base}/api/v1/installations/${id}/upgrade`, {});
  }

  upgradeAll(scopeKey: string): Observable<InstalledSkillDto[]> {
    return this.http.post<InstalledSkillDto[]>(`${this.base}/api/v1/scopes/${encodeURIComponent(scopeKey)}/upgrades`, {});
  }

  manifest(scopeKey: string): Observable<ManifestPreviewDto> {
    return this.http.get<ManifestPreviewDto>(`${this.base}/api/v1/scopes/${encodeURIComponent(scopeKey)}/manifest`);
  }

  contextBudget(scopeKey: string): Observable<ContextBudgetDto> {
    return this.http.get<ContextBudgetDto>(`${this.base}/api/v1/scopes/${encodeURIComponent(scopeKey)}/context-budget`);
  }

  mcpConfig(scopeKey: string): Observable<McpConfigDto> {
    return this.http.get<McpConfigDto>(`${this.base}/api/v1/scopes/${encodeURIComponent(scopeKey)}/mcp-config`);
  }
}
