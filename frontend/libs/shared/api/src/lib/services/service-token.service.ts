import { Injectable, inject } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { Observable } from 'rxjs';
import { CreateServiceTokenRequest, IssuedServiceToken, ServiceToken } from '@tpr/shared/types';
import { API_CONFIG } from '../api.config';

/**
 * REST client for tenant-scoped service tokens (`/api/v1/admin/service-tokens`, tenant ADMIN only).
 */
@Injectable({ providedIn: 'root' })
export class ServiceTokenService {
  private readonly http = inject(HttpClient);
  private readonly config = inject(API_CONFIG);

  private get baseUrl(): string {
    return `${this.config.backendUrl}/api/v1/admin/service-tokens`;
  }

  /** Lists active and revoked tokens. */
  list(): Observable<ServiceToken[]> {
    return this.http.get<ServiceToken[]>(this.baseUrl);
  }

  create(payload: CreateServiceTokenRequest): Observable<IssuedServiceToken> {
    return this.http.post<IssuedServiceToken>(this.baseUrl, payload);
  }

  revoke(id: string): Observable<void> {
    return this.http.delete<void>(`${this.baseUrl}/${id}`);
  }
}
