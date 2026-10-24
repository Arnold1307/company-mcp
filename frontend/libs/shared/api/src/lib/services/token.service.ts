import { Injectable, inject } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { Observable } from 'rxjs';
import {
  CreateTokenRequest,
  CreatedTokenResponse,
  PersonalAccessToken,
} from '@tpr/shared/types';
import { API_CONFIG } from '../api.config';

/**
 * REST client for Personal Access Tokens (`/api/v1/tokens`).
 */
@Injectable({ providedIn: 'root' })
export class TokenService {
  private readonly http = inject(HttpClient);
  private readonly config = inject(API_CONFIG);

  private get baseUrl(): string {
    return `${this.config.backendUrl}/api/v1/tokens`;
  }

  /** Lists the caller's active personal access tokens. */
  list(): Observable<PersonalAccessToken[]> {
    return this.http.get<PersonalAccessToken[]>(this.baseUrl);
  }

  /** Creates a new personal access token. Raw token is returned only once. */
  create(payload: CreateTokenRequest): Observable<CreatedTokenResponse> {
    return this.http.post<CreatedTokenResponse>(this.baseUrl, payload);
  }

  /** Revokes a token by its id. */
  revoke(tokenId: string): Observable<void> {
    return this.http.delete<void>(`${this.baseUrl}/${tokenId}`);
  }
}
