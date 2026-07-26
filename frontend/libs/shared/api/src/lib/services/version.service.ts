import { Injectable, inject } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { Observable, map } from 'rxjs';
import {
  CreateVersionPayload,
  TprItemVersion,
  findPublished,
} from '@tpr/shared/types';
import { API_CONFIG } from '../api.config';

/**
 * REST client for the version lifecycle endpoints nested under an item
 * (`/api/v1/items/{itemId}/versions`).
 *
 * The auth interceptor (from `@tpr/shared/auth`) attaches the PAT bearer header,
 * so this service only concerns itself with URLs and response typing.
 */
@Injectable({ providedIn: 'root' })
export class VersionService {
  private readonly http = inject(HttpClient);
  private readonly config = inject(API_CONFIG);

  private versionsUrl(itemId: string): string {
    return `${this.config.backendUrl}/api/v1/items/${itemId}/versions`;
  }

  /** Lists every version of an item, in the order the backend returns them. */
  list(itemId: string): Observable<TprItemVersion[]> {
    return this.http.get<TprItemVersion[]>(this.versionsUrl(itemId));
  }

  /** Fetches a single version by id. */
  get(itemId: string, versionId: string): Observable<TprItemVersion> {
    return this.http.get<TprItemVersion>(
      `${this.versionsUrl(itemId)}/${versionId}`,
    );
  }

  /**
   * Convenience wrapper over {@link list} that yields the item's single
   * `PUBLISHED` version, or `null` when the item has none yet.
   */
  getPublished(itemId: string): Observable<TprItemVersion | null> {
    return this.list(itemId).pipe(map((versions) => findPublished(versions)));
  }

  /** Creates a new DRAFT version (`POST .../versions`). */
  create(
    itemId: string,
    payload: CreateVersionPayload,
  ): Observable<TprItemVersion> {
    return this.http.post<TprItemVersion>(this.versionsUrl(itemId), payload);
  }

  /** DRAFT → PUBLISHED. Auto-deprecates the previously published version. */
  publish(itemId: string, versionId: string): Observable<TprItemVersion> {
    return this.transition(itemId, versionId, 'publish');
  }

  /** PUBLISHED → DEPRECATED. */
  deprecate(itemId: string, versionId: string): Observable<TprItemVersion> {
    return this.transition(itemId, versionId, 'deprecate');
  }

  /** DEPRECATED → ARCHIVED. */
  archive(itemId: string, versionId: string): Observable<TprItemVersion> {
    return this.transition(itemId, versionId, 'archive');
  }

  private transition(
    itemId: string,
    versionId: string,
    action: 'publish' | 'deprecate' | 'archive',
  ): Observable<TprItemVersion> {
    return this.http.put<TprItemVersion>(
      `${this.versionsUrl(itemId)}/${versionId}/${action}`,
      {},
    );
  }
}
