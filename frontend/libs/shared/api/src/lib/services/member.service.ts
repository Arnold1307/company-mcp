import { Injectable, inject } from '@angular/core';
import { HttpClient, HttpParams } from '@angular/common/http';
import { Observable } from 'rxjs';
import { Member, MemberScopeType, SetRoleRequest, UserSummary } from '@tpr/shared/types';
import { API_CONFIG } from '../api.config';

/** REST client for tenant member and role management (tenant ADMIN only). */
@Injectable({ providedIn: 'root' })
export class MemberService {
  private readonly http = inject(HttpClient);
  private readonly config = inject(API_CONFIG);

  private get apiUrl(): string {
    return `${this.config.backendUrl}/api/v1`;
  }

  /** Lists every role binding in the caller's tenant. */
  list(): Observable<Member[]> {
    return this.http.get<Member[]>(`${this.apiUrl}/members`);
  }

  /** Grants or changes a member's role on a scope (idempotent). */
  setRole(userId: string, req: SetRoleRequest): Observable<Member> {
    return this.http.put<Member>(`${this.apiUrl}/members/${userId}/roles`, req);
  }

  /** Removes a member's role binding on a scope. */
  removeRole(userId: string, scopeType: MemberScopeType, scopeId: string): Observable<void> {
    const params = new HttpParams().set('scopeType', scopeType).set('scopeId', scopeId);
    return this.http.delete<void>(`${this.apiUrl}/members/${userId}/roles`, { params });
  }

  /** Searches tenant users by name or email. */
  searchUsers(q: string): Observable<UserSummary[]> {
    const params = new HttpParams().set('q', q);
    return this.http.get<UserSummary[]>(`${this.apiUrl}/users`, { params });
  }
}
