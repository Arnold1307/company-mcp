import { Injectable, inject } from '@angular/core';
import { HttpClient, HttpParams } from '@angular/common/http';
import { Observable } from 'rxjs';
import {
  AddRepoRequest,
  DiscoverRepoResponse,
  FavoriteSkillResponse,
  ImportSkillRequest,
  RemoteSkillResponse,
  SkillPublicationDto,
} from '@tpr/shared/types';
import { API_CONFIG } from '../api.config';

@Injectable({ providedIn: 'root' })
export class DiscoverApiService {
  private readonly http = inject(HttpClient);
  private readonly config = inject(API_CONFIG);

  private get base(): string {
    return this.config.backendUrl;
  }

  listRepos(): Observable<DiscoverRepoResponse[]> {
    return this.http.get<DiscoverRepoResponse[]>(`${this.base}/api/v1/discover/repos`);
  }

  addRepo(req: AddRepoRequest): Observable<DiscoverRepoResponse> {
    return this.http.post<DiscoverRepoResponse>(`${this.base}/api/v1/discover/repos`, req);
  }

  deleteRepo(id: string): Observable<void> {
    return this.http.delete<void>(`${this.base}/api/v1/discover/repos/${id}`);
  }

  listRepoSkills(repoId: string): Observable<RemoteSkillResponse[]> {
    return this.http.get<RemoteSkillResponse[]>(`${this.base}/api/v1/discover/repos/${repoId}/skills`);
  }

  getSkillContent(repoId: string, path: string): Observable<{ content: string }> {
    return this.http.get<{ content: string }>(`${this.base}/api/v1/discover/repos/${repoId}/skills/content`, {
      params: new HttpParams().set('path', path),
    });
  }

  favoriteRepo(repoId: string): Observable<void> {
    return this.http.post<void>(`${this.base}/api/v1/discover/repos/${repoId}/favorite`, {});
  }

  unfavoriteRepo(repoId: string): Observable<void> {
    return this.http.delete<void>(`${this.base}/api/v1/discover/repos/${repoId}/favorite`);
  }

  listFavoriteSkills(): Observable<FavoriteSkillResponse[]> {
    return this.http.get<FavoriteSkillResponse[]>(`${this.base}/api/v1/discover/skills/favorites`);
  }

  favoriteSkill(repoId: string, skillPath: string, title: string): Observable<FavoriteSkillResponse> {
    return this.http.post<FavoriteSkillResponse>(`${this.base}/api/v1/discover/skills/favorite`, {
      repoId,
      skillPath,
      title,
    });
  }

  removeFavoriteSkill(repoId: string, skillPath: string): Observable<void> {
    return this.http.delete<void>(`${this.base}/api/v1/discover/skills/favorite`, {
      params: new HttpParams().set('repoId', repoId).set('skillPath', skillPath),
    });
  }

  importSkill(req: ImportSkillRequest): Observable<SkillPublicationDto> {
    return this.http.post<SkillPublicationDto>(`${this.base}/api/v1/discover/import`, req);
  }
}
