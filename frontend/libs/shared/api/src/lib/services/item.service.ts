import { Injectable, inject } from '@angular/core';
import { HttpClient, HttpParams } from '@angular/common/http';
import { Observable, map } from 'rxjs';
import {
  BundleImportResult,
  CreateItemPayload,
  ItemBundle,
  ItemType,
  PagedResponse,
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

  /**
   * Lists catalog items with server-side pagination and returns items
   * alongside header-derived metadata (totalCount, totalPages, page, size).
   */
  listPaged(
    type?: ItemType,
    scope?: ScopeType,
    projectSlug?: string,
    page = 0,
    size = 12
  ): Observable<PagedResponse<TprItem>> {
    let params = new HttpParams()
      .set('page', page.toString())
      .set('size', size.toString());
    if (type) params = params.set('type', type);
    if (scope) params = params.set('scope', scope);
    if (projectSlug) params = params.set('projectSlug', projectSlug);

    return this.http
      .get<TprItem[]>(this.baseUrl, { params, observe: 'response' })
      .pipe(
        map((res) => {
          const totalCount = parseInt(res.headers.get('X-Total-Count') ?? '0', 10);
          const totalPages = parseInt(res.headers.get('X-Total-Pages') ?? '1', 10);
          const pageNumber = parseInt(res.headers.get('X-Page-Number') ?? `${page}`, 10);
          const pageSize = parseInt(res.headers.get('X-Page-Size') ?? `${size}`, 10);
          return {
            items: res.body ?? [],
            totalCount,
            totalPages,
            page: pageNumber,
            size: pageSize,
          };
        })
      );
  }

  /** Fetches a single catalog item by id. */
  get(itemId: string): Observable<TprItem> {
    return this.http.get<TprItem>(`${this.baseUrl}/${itemId}`);
  }

  exportBundle(itemId: string): Observable<ItemBundle> {
    return this.http.get<ItemBundle>(`${this.baseUrl}/${itemId}/export`);
  }

  importBundle(bundle: ItemBundle, dryRun = false): Observable<BundleImportResult> {
    let params = new HttpParams();
    if (dryRun) params = params.set('dryRun', 'true');
    return this.http.post<BundleImportResult>(`${this.baseUrl}/import`, bundle, { params });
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
