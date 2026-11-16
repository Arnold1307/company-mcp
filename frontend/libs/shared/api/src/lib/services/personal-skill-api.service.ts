import { Injectable, inject } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { Observable } from 'rxjs';
import {
  ChatMessageRequest,
  ChatMessageResponse,
  PersonalSkillResponse,
  PersonalSkillVersionResponse,
  PublishToTeamRequest,
  SavePersonalSkillRequest,
  SkillAuditResponse,
  SkillBenchmarkResponse,
  SkillTestResponse,
} from '@tpr/shared/types';
import { API_CONFIG } from '../api.config';

@Injectable({ providedIn: 'root' })
export class PersonalSkillApiService {
  private readonly http = inject(HttpClient);
  private readonly config = inject(API_CONFIG);

  private get base(): string {
    return this.config.backendUrl;
  }

  chat(req: ChatMessageRequest): Observable<ChatMessageResponse> {
    return this.http.post<ChatMessageResponse>(`${this.base}/api/v1/my-skills/chat`, req);
  }

  audit(req: SavePersonalSkillRequest): Observable<SkillAuditResponse> {
    return this.http.post<SkillAuditResponse>(`${this.base}/api/v1/my-skills/audit`, req);
  }

  test(req: SavePersonalSkillRequest & { testPrompt: string }): Observable<SkillTestResponse> {
    return this.http.post<SkillTestResponse>(`${this.base}/api/v1/my-skills/test`, req);
  }

  benchmark(req: Partial<SavePersonalSkillRequest> & { customTestPrompts?: string[] }): Observable<SkillBenchmarkResponse> {
    return this.http.post<SkillBenchmarkResponse>(`${this.base}/api/v1/my-skills/benchmark`, req);
  }

  listMine(): Observable<PersonalSkillResponse[]> {
    return this.http.get<PersonalSkillResponse[]>(`${this.base}/api/v1/my-skills`);
  }

  getById(id: string): Observable<PersonalSkillResponse> {
    return this.http.get<PersonalSkillResponse>(`${this.base}/api/v1/my-skills/${id}`);
  }

  save(req: SavePersonalSkillRequest): Observable<PersonalSkillResponse> {
    return this.http.post<PersonalSkillResponse>(`${this.base}/api/v1/my-skills`, req);
  }

  update(id: string, req: SavePersonalSkillRequest): Observable<PersonalSkillResponse> {
    return this.http.put<PersonalSkillResponse>(`${this.base}/api/v1/my-skills/${id}`, req);
  }

  listVersions(id: string): Observable<PersonalSkillVersionResponse[]> {
    return this.http.get<PersonalSkillVersionResponse[]>(`${this.base}/api/v1/my-skills/${id}/versions`);
  }

  activateVersion(id: string, versionNumber: number): Observable<PersonalSkillResponse> {
    return this.http.post<PersonalSkillResponse>(
      `${this.base}/api/v1/my-skills/${id}/versions/${versionNumber}/activate`,
      {},
    );
  }

  delete(id: string): Observable<void> {
    return this.http.delete<void>(`${this.base}/api/v1/my-skills/${id}`);
  }

  publishToTeam(id: string, req: PublishToTeamRequest): Observable<PersonalSkillResponse> {
    return this.http.post<PersonalSkillResponse>(`${this.base}/api/v1/my-skills/${id}/publish-to-team`, req);
  }

  forkFromCatalog(skillId: string): Observable<PersonalSkillResponse> {
    return this.http.post<PersonalSkillResponse>(`${this.base}/api/v1/my-skills/fork/${skillId}`, {});
  }

  exportZip(id: string): Observable<Blob> {
    return this.http.get(`${this.base}/api/v1/my-skills/${id}/export-zip`, { responseType: 'blob' });
  }
}
