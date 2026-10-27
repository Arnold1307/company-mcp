import { Injectable, inject } from '@angular/core';
import { HttpClient, HttpParams } from '@angular/common/http';
import { Observable } from 'rxjs';
import { AuditEvent, AuditSearchFilters } from '@tpr/shared/types';
import { API_CONFIG } from '../api.config';

/** REST client for tenant admin audit history (`/api/v1/audit`). */
@Injectable({ providedIn: 'root' })
export class AuditService {
  private readonly http = inject(HttpClient);
  private readonly config = inject(API_CONFIG);

  list(filters: AuditSearchFilters = {}): Observable<AuditEvent[]> {
    let params = new HttpParams();
    for (const key of ['from', 'to', 'actor', 'targetId'] as const) {
      const value = filters[key];
      if (value) params = params.set(key, value);
    }
    return this.http.get<AuditEvent[]>(`${this.config.backendUrl}/api/v1/audit`, { params });
  }
}
