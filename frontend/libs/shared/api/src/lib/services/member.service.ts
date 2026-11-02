import { Injectable, inject } from '@angular/core';
import { HttpClient, HttpParams } from '@angular/common/http';
import { Observable } from 'rxjs';
import { Member, SetRoleRequest, UserSummary } from '@tpr/shared/types';
import { API_CONFIG } from '../api.config';

@Injectable({ providedIn: 'root' })
export class MemberService {
  private readonly http = inject(HttpClient);
  private readonly config = inject(API_CONFIG);

  private get baseUrl(): string {
    return `${this.config.backendUrl}/api/v1`;
  }

  /** Lists all role bindings in the current tenant. */
  list(): Observable<Member[]> {
    return this.http.get<Member[]>(`${this.baseUrl}/members`);
  }

  /** Searches users within the tenant for invitation / role binding. */
  searchUsers(query?: string): Observable<UserSummary[]> {
    let params = new HttpParams();
    if (query) {
      params = params.set('q', query);
    }
    return this.http.get<UserSummary[]>(`${this.baseUrl}/users`, { params });
  }

  /** Assigns or updates a role binding for a user. */
  setRole(userId: string, req: SetRoleRequest): Observable<Member> {
    return this.http.put<Member>(`${this.baseUrl}/members/${userId}/roles`, req);
  }

  /** Removes a role binding for a user. */
  removeRole(userId: string, scopeType: 'TENANT' | 'PROJECT', scopeId: string): Observable<void> {
    const params = new HttpParams()
      .set('scopeType', scopeType)
      .set('scopeId', scopeId);
    return this.http.delete<void>(`${this.baseUrl}/members/${userId}/roles`, { params });
  }
}
