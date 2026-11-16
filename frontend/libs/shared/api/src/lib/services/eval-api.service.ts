import { Injectable, inject } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { Observable } from 'rxjs';
import {
  EvalModelRef,
  EvalRunListItem,
  EvalRunRequest,
  EvalRunResponse,
} from '@tpr/shared/types';
import { API_CONFIG } from '../api.config';

@Injectable({ providedIn: 'root' })
export class EvalApiService {
  private readonly http = inject(HttpClient);
  private readonly config = inject(API_CONFIG);

  private get base(): string {
    return this.config.backendUrl;
  }

  models(): Observable<EvalModelRef[]> {
    return this.http.get<EvalModelRef[]>(`${this.base}/api/v1/evals/models`);
  }

  run(req: EvalRunRequest): Observable<EvalRunResponse> {
    return this.http.post<EvalRunResponse>(`${this.base}/api/v1/evals/run`, req);
  }

  listRuns(): Observable<EvalRunListItem[]> {
    return this.http.get<EvalRunListItem[]>(`${this.base}/api/v1/evals/runs`);
  }

  getRun(id: string): Observable<EvalRunResponse> {
    return this.http.get<EvalRunResponse>(`${this.base}/api/v1/evals/runs/${id}`);
  }

  deleteRun(id: string): Observable<void> {
    return this.http.delete<void>(`${this.base}/api/v1/evals/runs/${id}`);
  }
}
