import { Injectable, inject } from '@angular/core';
import { HttpClient, HttpParams } from '@angular/common/http';
import { Observable } from 'rxjs';
import {
  AcceptProposalRequest,
  DismissProposalRequest,
  RuleProposalResponse,
  SkillPublicationDto,
} from '@tpr/shared/types';
import { API_CONFIG } from '../api.config';

@Injectable({ providedIn: 'root' })
export class RuleProposalApiService {
  private readonly http = inject(HttpClient);
  private readonly config = inject(API_CONFIG);

  private get base(): string {
    return this.config.backendUrl;
  }

  list(state?: string): Observable<RuleProposalResponse[]> {
    let params = new HttpParams();
    if (state) params = params.set('state', state);
    return this.http.get<RuleProposalResponse[]>(`${this.base}/api/v1/rule-proposals`, { params });
  }

  get(id: string): Observable<RuleProposalResponse> {
    return this.http.get<RuleProposalResponse>(`${this.base}/api/v1/rule-proposals/${id}`);
  }

  accept(id: string, req: AcceptProposalRequest): Observable<SkillPublicationDto> {
    return this.http.post<SkillPublicationDto>(`${this.base}/api/v1/rule-proposals/${id}/accept`, req);
  }

  dismiss(id: string, req: DismissProposalRequest): Observable<RuleProposalResponse> {
    return this.http.post<RuleProposalResponse>(`${this.base}/api/v1/rule-proposals/${id}/dismiss`, req);
  }
}
