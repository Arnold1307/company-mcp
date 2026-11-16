import { Injectable, inject } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { Observable } from 'rxjs';
import {
  CategoryDto,
  CreateCategoryRequest,
  CreateTeamRequest,
  MeDto,
  ScopeDto,
  TeamDto,
  TeamMemberDto,
} from '@tpr/shared/types';
import { API_CONFIG } from '../api.config';

@Injectable({ providedIn: 'root' })
export class OrgApiService {
  private readonly http = inject(HttpClient);
  private readonly config = inject(API_CONFIG);

  private get base(): string {
    return this.config.backendUrl;
  }

  me(): Observable<MeDto> {
    return this.http.get<MeDto>(`${this.base}/api/v1/me`);
  }

  scopes(): Observable<ScopeDto[]> {
    return this.http.get<ScopeDto[]>(`${this.base}/api/v1/scopes`);
  }

  listTeams(): Observable<TeamDto[]> {
    return this.http.get<TeamDto[]>(`${this.base}/api/v1/teams`);
  }

  createTeam(req: CreateTeamRequest): Observable<TeamDto> {
    return this.http.post<TeamDto>(`${this.base}/api/v1/teams`, req);
  }

  deleteTeam(id: string): Observable<void> {
    return this.http.delete<void>(`${this.base}/api/v1/teams/${id}`);
  }

  listTeamMembers(teamId: string): Observable<TeamMemberDto[]> {
    return this.http.get<TeamMemberDto[]>(`${this.base}/api/v1/teams/${teamId}/members`);
  }

  addTeamMember(teamId: string, userId: string): Observable<void> {
    return this.http.post<void>(`${this.base}/api/v1/teams/${teamId}/members`, { userId });
  }

  removeTeamMember(teamId: string, userId: string): Observable<void> {
    return this.http.delete<void>(`${this.base}/api/v1/teams/${teamId}/members/${userId}`);
  }

  listCategories(): Observable<CategoryDto[]> {
    return this.http.get<CategoryDto[]>(`${this.base}/api/v1/categories`);
  }

  createCategory(req: CreateCategoryRequest): Observable<CategoryDto> {
    return this.http.post<CategoryDto>(`${this.base}/api/v1/categories`, req);
  }

  deleteCategory(id: string): Observable<void> {
    return this.http.delete<void>(`${this.base}/api/v1/categories/${id}`);
  }
}
