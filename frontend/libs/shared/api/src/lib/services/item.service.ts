import { Injectable, inject } from '@angular/core';
import { HttpClient, HttpParams } from '@angular/common/http';
import { Observable } from 'rxjs';
import {
  CreateItemPayload,
  ItemType,
  ScopeType,
  TprItem,
  UpdateItemPayload,
} from '@tpr/shared/types';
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
   * Lists the catalog items visible to the current principal.
   * Optional filters: {@link type} (TOOL|PROMPT|RESOURCE), {@link scope}
   * (TENANT|PROJECT|USER), and {@link projectSlug} (project identifier).
   */
  list(type?: ItemType, scope?: ScopeType, projectSlug?: string): Observable<TprItem[]> {
    let params = new HttpParams();
    if (type) params = params.set('type', type);
    if (scope) params = params.set('scope', scope);
    if (projectSlug) params = params.set('projectSlug', projectSlug);
    return this.http.get<TprItem[]>(this.baseUrl, { params });
  }

  /** Fetches a single catalog item by id. */
  get(itemId: string): Observable<TprItem> {
    return this.http.get<TprItem>(`${this.baseUrl}/${itemId}`);
  }

  /**
   * Fetches a single catalog item by id (`GET /api/v1/items/{itemId}`). Alias of
   * {@link get} with the more explicit name used by the detail/edit pages.
   */
  getById(itemId: string): Observable<TprItem> {
    return this.get(itemId);
  }

  /** Creates a new catalog item (`POST /api/v1/items`). */
  create(payload: CreateItemPayload): Observable<TprItem> {
    return this.http.post<TprItem>(this.baseUrl, payload);
  }

  /** Updates the mutable attributes of an item (`PUT /api/v1/items/{itemId}`). */
  update(itemId: string, payload: UpdateItemPayload): Observable<TprItem> {
    return this.http.put<TprItem>(`${this.baseUrl}/${itemId}`, payload);
  }

  /** Deletes an item (`DELETE /api/v1/items/{itemId}`). Resolves with no body. */
  delete(itemId: string): Observable<void> {
    return this.http.delete<void>(`${this.baseUrl}/${itemId}`);
  }
}
