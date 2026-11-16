import { Injectable, inject } from '@angular/core';
import { HttpClient, HttpParams } from '@angular/common/http';
import { Observable } from 'rxjs';
import {
  AiRouteDto,
  AiSettingsDto,
  AiTestRequest,
  AiTestResultDto,
  AuditChainStatusDto,
  GovernanceAuditEventDto,
  HubMetricsDto,
  SkillRecommendationDto,
} from '@tpr/shared/types';
import { API_CONFIG } from '../api.config';

@Injectable({ providedIn: 'root' })
export class GovernanceOpsApiService {
  private readonly http = inject(HttpClient);
  private readonly config = inject(API_CONFIG);

  private get base(): string {
    return this.config.backendUrl;
  }

  metrics(): Observable<HubMetricsDto> {
    return this.http.get<HubMetricsDto>(`${this.base}/api/v1/insights/metrics`);
  }

  recommendations(limit = 8): Observable<SkillRecommendationDto[]> {
    return this.http.get<SkillRecommendationDto[]>(`${this.base}/api/v1/insights/recommendations`, {
      params: new HttpParams().set('limit', String(limit)),
    });
  }

  listAuditEvents(action?: string, objectType?: string, page = 0, size = 50): Observable<GovernanceAuditEventDto[]> {
    let params = new HttpParams().set('page', String(page)).set('size', String(size));
    if (action) params = params.set('action', action);
    if (objectType) params = params.set('objectType', objectType);
    return this.http.get<GovernanceAuditEventDto[]>(`${this.base}/api/v1/governance/audit`, { params });
  }

  verifyAuditChain(): Observable<AuditChainStatusDto> {
    return this.http.get<AuditChainStatusDto>(`${this.base}/api/v1/governance/audit/verify`);
  }

  aiSettings(): Observable<AiSettingsDto> {
    return this.http.get<AiSettingsDto>(`${this.base}/api/v1/admin/settings/ai`);
  }

  updateAiRoute(purpose: string, route: AiRouteDto): Observable<AiRouteDto> {
    return this.http.put<AiRouteDto>(`${this.base}/api/v1/admin/settings/ai/routes/${purpose}`, route);
  }

  testAiConnection(req: AiTestRequest): Observable<AiTestResultDto> {
    return this.http.post<AiTestResultDto>(`${this.base}/api/v1/admin/settings/ai/test`, req);
  }
}
