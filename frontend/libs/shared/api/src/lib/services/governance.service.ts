import { Injectable, inject } from '@angular/core';
import { HttpClient, HttpParams } from '@angular/common/http';
import { Observable } from 'rxjs';
import {
  ModelApproval,
  ModelApprovalRequest,
  RunCost,
  RunLedgerEntry,
} from '@tpr/shared/types';
import { API_CONFIG } from '../api.config';

/**
 * REST client for the governance area (ADMIN only on the backend).
 *
 * The vergleichslog endpoint (`/api/v1/models/comparisons`) is not wrapped here: it is
 * protected by the service token, which must never reach the browser.
 */
@Injectable({ providedIn: 'root' })
export class GovernanceService {
  private readonly http = inject(HttpClient);
  private readonly config = inject(API_CONFIG);

  private get base(): string {
    return this.config.backendUrl;
  }

  /** All registry entries of the tenant, including inactive ones. */
  listRegistry(): Observable<ModelApproval[]> {
    return this.http.get<ModelApproval[]>(`${this.base}/api/v1/models/registry`);
  }

  /** Creates or updates a registry entry (upsert by model id). */
  saveRegistry(request: ModelApprovalRequest): Observable<ModelApproval> {
    return this.http.put<ModelApproval>(`${this.base}/api/v1/models/registry`, request);
  }

  /** Single runs with skill, model and classification. Optional ISO dates `YYYY-MM-DD`. */
  ledger(from?: string, to?: string): Observable<RunLedgerEntry[]> {
    return this.http.get<RunLedgerEntry[]>(`${this.base}/api/v1/analytics/laeufe`, {
      params: this.period(from, to),
    });
  }

  /** Cost sum per run reference. Optional ISO dates `YYYY-MM-DD`. */
  costs(from?: string, to?: string): Observable<RunCost[]> {
    return this.http.get<RunCost[]>(`${this.base}/api/v1/analytics/kosten`, {
      params: this.period(from, to),
    });
  }

  private period(from?: string, to?: string): HttpParams {
    let params = new HttpParams();
    if (from) {
      params = params.set('from', from);
    }
    if (to) {
      params = params.set('to', to);
    }
    return params;
  }
}
