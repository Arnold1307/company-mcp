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

  /** Creates a new project in the tenant. */
  create(tenantSlug: string, project: { slug: string; name: string }): Observable<Project> {
    return this.http.post<Project>(this.baseUrl(tenantSlug), project);
  }

  /** Renames an existing project. */
  rename(tenantSlug: string, projectSlug: string, name: string): Observable<Project> {
    return this.http.put<Project>(`${this.baseUrl(tenantSlug)}/${projectSlug}`, { name });
  }

  /** Deletes an empty project. */
  delete(tenantSlug: string, projectSlug: string): Observable<void> {
    return this.http.delete<void>(`${this.baseUrl(tenantSlug)}/${projectSlug}`);
  }

  /**
   * Resolves the effective MCP item set (`USER > PROJECT > TENANT` precedence)
   * for the current user in the given optional project context.
   */
  resolveEffectiveSet(projectSlug?: string | null): Observable<ResolvedMcpItem[]> {
    let params = new HttpParams();
    if (projectSlug) {
      params = params.set('projectSlug', projectSlug);
    }
    return this.http.get<ResolvedMcpItem[]>(`${this.config.backendUrl}/api/v1/resolve`, {
      params,
    });
  }
}
