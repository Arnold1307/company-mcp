import { Injectable, inject } from '@angular/core';
import { HttpClient, HttpParams } from '@angular/common/http';
import { Observable } from 'rxjs';
import { SearchHit } from '@tpr/shared/types';
import { API_CONFIG } from '../api.config';

/**
 * REST client for hybrid search (`/api/v1/search`).
 */
@Injectable({ providedIn: 'root' })
export class SearchService {
  private readonly http = inject(HttpClient);
  private readonly config = inject(API_CONFIG);

  private get baseUrl(): string {
    return `${this.config.backendUrl}/api/v1/search`;
  }

  /** Searches catalog items using hybrid vector + full-text search. */
  search(query: string, projectSlug?: string, limit = 10): Observable<SearchHit[]> {
    let params = new HttpParams()
      .set('q', query)
      .set('limit', limit.toString());

    if (projectSlug) {
      params = params.set('projectSlug', projectSlug);
    }

    return this.http.get<SearchHit[]>(this.baseUrl, { params });
  }
}
