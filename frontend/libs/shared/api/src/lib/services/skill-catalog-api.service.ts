import { Injectable, inject } from '@angular/core';
import { HttpClient, HttpParams } from '@angular/common/http';
import { Observable } from 'rxjs';
import {
  CommentDto,
  CreateSkillRequest,
  DiffDto,
  FacetsDto,
  FileContentDto,
  FileDto,
  RateRequest,
  RatingDto,
  RatingPageDto,
  RatingSummaryDto,
  SearchIndexStatusDto,
  SkillDetailDto,
  SkillPublicationDto,
  SkillDraftRequest,
  SkillDraftResponse,
  SkillExecutionResultDto,
  SkillPageDto,
  TrendDto,
  UsageSeriesDto,
} from '@tpr/shared/types';
import { API_CONFIG } from '../api.config';

export interface SkillSearchFilter {
  q?: string;
  category?: string;
  roles?: string[];
  levels?: string[];
  minRating?: number;
  platform?: string;
  verified?: boolean;
  sort?: string;
  page?: number;
  size?: number;
}

@Injectable({ providedIn: 'root' })
export class SkillCatalogApiService {
  private readonly http = inject(HttpClient);
  private readonly config = inject(API_CONFIG);

  private get base(): string {
    return this.config.backendUrl;
  }

  search(filter: SkillSearchFilter = {}): Observable<SkillPageDto> {
    let params = new HttpParams();
    if (filter.q) params = params.set('q', filter.q);
    if (filter.category) params = params.set('category', filter.category);
    if (filter.roles?.length) filter.roles.forEach((r) => (params = params.append('roles', r)));
    if (filter.levels?.length) filter.levels.forEach((l) => (params = params.append('levels', l)));
    if (filter.minRating != null) params = params.set('minRating', String(filter.minRating));
    if (filter.platform) params = params.set('platform', filter.platform);
    if (filter.verified != null) params = params.set('verified', String(filter.verified));
    if (filter.sort) params = params.set('sort', filter.sort);
    if (filter.page != null) params = params.set('page', String(filter.page));
    if (filter.size != null) params = params.set('size', String(filter.size));
    return this.http.get<SkillPageDto>(`${this.base}/api/v1/skills`, { params });
  }

  facets(q?: string): Observable<FacetsDto> {
    let params = new HttpParams();
    if (q) params = params.set('q', q);
    return this.http.get<FacetsDto>(`${this.base}/api/v1/skills/facets`, { params });
  }

  trends(): Observable<TrendDto[]> {
    return this.http.get<TrendDto[]>(`${this.base}/api/v1/skills/trends`);
  }

  generateAiDraft(req: SkillDraftRequest): Observable<SkillDraftResponse> {
    return this.http.post<SkillDraftResponse>(`${this.base}/api/v1/skills/ai-draft`, req);
  }

  createSkill(req: CreateSkillRequest): Observable<SkillPublicationDto> {
    return this.http.post<SkillPublicationDto>(`${this.base}/api/v1/skills`, req);
  }

  detail(name: string, scope?: string, version?: string): Observable<SkillDetailDto> {
    let params = this.scopeParams(scope);
    if (version) params = params.set('version', version);
    return this.http.get<SkillDetailDto>(`${this.base}/api/v1/skills/${encodeURIComponent(name)}`, { params });
  }

  files(name: string, version: string, scope?: string): Observable<FileDto[]> {
    return this.http.get<FileDto[]>(
      `${this.base}/api/v1/skills/${encodeURIComponent(name)}/versions/${encodeURIComponent(version)}/files`,
      { params: this.scopeParams(scope) },
    );
  }

  fileContent(name: string, version: string, path: string, scope?: string): Observable<FileContentDto> {
    const params = this.scopeParams(scope).set('path', path);
    return this.http.get<FileContentDto>(
      `${this.base}/api/v1/skills/${encodeURIComponent(name)}/versions/${encodeURIComponent(version)}/file`,
      { params },
    );
  }

  diff(name: string, from: string, to: string, scope?: string): Observable<DiffDto> {
    const params = this.scopeParams(scope).set('from', from).set('to', to);
    return this.http.get<DiffDto>(`${this.base}/api/v1/skills/${encodeURIComponent(name)}/diff`, { params });
  }

  usage(name: string, weeks = 8, scope?: string): Observable<UsageSeriesDto> {
    const params = this.scopeParams(scope).set('weeks', String(weeks));
    return this.http.get<UsageSeriesDto>(`${this.base}/api/v1/skills/${encodeURIComponent(name)}/usage`, { params });
  }

  exportZip(name: string, scope?: string, version?: string): Observable<Blob> {
    let params = this.scopeParams(scope);
    if (version) params = params.set('version', version);
    return this.http.get(`${this.base}/api/v1/skills/${encodeURIComponent(name)}/export-zip`, {
      params,
      responseType: 'blob',
    });
  }

  watch(name: string, scope?: string): Observable<void> {
    return this.http.put<void>(`${this.base}/api/v1/skills/${encodeURIComponent(name)}/watch`, {}, { params: this.scopeParams(scope) });
  }

  unwatch(name: string, scope?: string): Observable<void> {
    return this.http.delete<void>(`${this.base}/api/v1/skills/${encodeURIComponent(name)}/watch`, { params: this.scopeParams(scope) });
  }

  toggleLike(name: string, scope?: string): Observable<{ liked: boolean; likeCount: number }> {
    return this.http.post<{ liked: boolean; likeCount: number }>(
      `${this.base}/api/v1/skills/${encodeURIComponent(name)}/like`,
      {},
      { params: this.scopeParams(scope) },
    );
  }

  listComments(name: string, scope?: string): Observable<CommentDto[]> {
    return this.http.get<CommentDto[]>(`${this.base}/api/v1/skills/${encodeURIComponent(name)}/comments`, {
      params: this.scopeParams(scope),
    });
  }

  addComment(name: string, content: string, scope?: string): Observable<CommentDto> {
    return this.http.post<CommentDto>(
      `${this.base}/api/v1/skills/${encodeURIComponent(name)}/comments`,
      { content },
      { params: this.scopeParams(scope) },
    );
  }

  listRatings(name: string, scope?: string, page = 0, size = 20): Observable<RatingPageDto> {
    const params = this.scopeParams(scope).set('page', String(page)).set('size', String(size));
    return this.http.get<RatingPageDto>(`${this.base}/api/v1/skills/${encodeURIComponent(name)}/ratings`, { params });
  }

  ratingSummary(name: string, scope?: string): Observable<RatingSummaryDto> {
    return this.http.get<RatingSummaryDto>(`${this.base}/api/v1/skills/${encodeURIComponent(name)}/ratings/summary`, {
      params: this.scopeParams(scope),
    });
  }

  rate(name: string, req: RateRequest, scope?: string): Observable<RatingDto> {
    return this.http.put<RatingDto>(`${this.base}/api/v1/skills/${encodeURIComponent(name)}/ratings/mine`, req, {
      params: this.scopeParams(scope),
    });
  }

  deleteRating(name: string, scope?: string): Observable<void> {
    return this.http.delete<void>(`${this.base}/api/v1/skills/${encodeURIComponent(name)}/ratings/mine`, {
      params: this.scopeParams(scope),
    });
  }

  reportIssue(name: string, text: string, scope?: string): Observable<void> {
    return this.http.post<void>(
      `${this.base}/api/v1/skills/${encodeURIComponent(name)}/issues`,
      { text },
      { params: this.scopeParams(scope) },
    );
  }

  execute(skillId: string, scopeKey?: string, params?: Record<string, unknown>): Observable<SkillExecutionResultDto> {
    return this.http.post<SkillExecutionResultDto>(`${this.base}/api/v1/skills/executions/execute`, {
      skillId,
      scopeKey,
      params: params ?? {},
    });
  }

  myExecutionHistory(limit = 20): Observable<SkillExecutionResultDto[]> {
    return this.http.get<SkillExecutionResultDto[]>(`${this.base}/api/v1/skills/executions/my-history`, {
      params: new HttpParams().set('limit', String(limit)),
    });
  }

  searchStatus(): Observable<SearchIndexStatusDto> {
    return this.http.get<SearchIndexStatusDto>(`${this.base}/api/v1/admin/search/status`);
  }

  reindex(): Observable<void> {
    return this.http.post<void>(`${this.base}/api/v1/admin/search/reindex`, {});
  }

  private scopeParams(scope?: string): HttpParams {
    let params = new HttpParams();
    if (scope) params = params.set('scope', scope);
    return params;
  }
}
