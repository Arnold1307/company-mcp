import { Injectable, inject } from '@angular/core';
import { HttpClient, HttpParams } from '@angular/common/http';
import { Observable } from 'rxjs';
import { ItemType, TprItem } from '@tpr/shared/types';
import { API_CONFIG } from '../api.config';

/**
 * REST client for the catalog `/api/v1/items` endpoints.
 *
 * The auth interceptor (from `@tpr/shared/auth`) attaches the PAT bearer header
 * and `withCredentials`, so this service only concerns itself with URLs, query
 * parameters and response typing.
 */
@Injectable({ providedIn: 'root' })
export class ItemService {
  private readonly http = inject(HttpClient);
  private readonly config = inject(API_CONFIG);

  private get baseUrl(): string {
    return `${this.config.backendUrl}/api/v1/items`;
  }

  /**
   * Lists the catalog items visible to the current principal. When {@link type}
   * is supplied the backend filters server-side (`?type=TOOL|PROMPT|RESOURCE`).
   */
  list(type?: ItemType): Observable<TprItem[]> {
    const options = type ? { params: new HttpParams().set('type', type) } : {};
    return this.http.get<TprItem[]>(this.baseUrl, options);
  }

  /** Fetches a single catalog item by id. */
  get(itemId: string): Observable<TprItem> {
    return this.http.get<TprItem>(`${this.baseUrl}/${itemId}`);
  }
}
