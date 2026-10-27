import { Injectable, inject } from '@angular/core';
import { HttpClient, HttpParams } from '@angular/common/http';
import { Observable } from 'rxjs';
import { Project, ResolvedMcpItem } from '@tpr/shared/types';
import { API_CONFIG } from '../api.config';

/**
 * REST client for tenant projects (`/api/v1/tenants/{tenantSlug}/projects`)
 * and effective MCP set resolution (`/api/v1/resolve`).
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

  /** Creates a project in the tenant (tenant ADMIN only). */
  create(tenantSlug: string, req: { slug: string; name: string }): Observable<Project> {
    return this.http.post<Project>(this.baseUrl(tenantSlug), req);
  }

  /** Renames a project (tenant ADMIN only). */
  rename(tenantSlug: string, projectSlug: string, name: string): Observable<Project> {
    return this.http.put<Project>(`${this.baseUrl(tenantSlug)}/${projectSlug}`, { name });
  }

  /** Deletes a project; the backend answers 409 if it still has items or usage history. */
  delete(tenantSlug: string, projectSlug: string): Observable<void> {
    return this.http.delete<void>(`${this.baseUrl(tenantSlug)}/${projectSlug}`);
  }

  /**
   * Resolves the effective MCP item set (`USER > PROJECT > TENANT` precedence)
   * for the current user in the given optional project context, optionally
   * simulating how publishing a draft item version would affect the catalog.
   */
  resolveEffectiveSet(
    projectSlug?: string | null,
    simulateVersionId?: string | null,
  ): Observable<ResolvedMcpItem[]> {
    let params = new HttpParams();
    if (projectSlug) {
      params = params.set('projectSlug', projectSlug);
    }
    if (simulateVersionId) {
      params = params.set('simulateVersionId', simulateVersionId);
    }
    return this.http.get<ResolvedMcpItem[]>(`${this.config.backendUrl}/api/v1/resolve`, {
      params,
    });
  }
}