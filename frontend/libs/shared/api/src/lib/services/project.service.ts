import { Injectable, inject } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { Observable } from 'rxjs';
import { Project } from '@tpr/shared/types';
import { API_CONFIG } from '../api.config';

/**
 * REST client for tenant projects (`/api/v1/tenants/{tenantSlug}/projects`).
 */
@Injectable({ providedIn: 'root' })
export class ProjectService {
  private readonly http = inject(HttpClient);
  private readonly config = inject(API_CONFIG);

  private baseUrl(tenantSlug: string): string {
    return `${this.config.backendUrl}/api/v1/tenants/${tenantSlug}/projects`;
  }

  /** Lists projects belonging to the specified tenant. */
  list(tenantSlug: string): Observable<Project[]> {
    return this.http.get<Project[]>(this.baseUrl(tenantSlug));
  }

  /** Fetches a single project by its slug. */
  get(tenantSlug: string, projectSlug: string): Observable<Project> {
    return this.http.get<Project>(`${this.baseUrl(tenantSlug)}/${projectSlug}`);
  }
}
