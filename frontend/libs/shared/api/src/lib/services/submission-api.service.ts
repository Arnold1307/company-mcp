import { Injectable, inject } from '@angular/core';
import { HttpClient, HttpParams } from '@angular/common/http';
import { Observable } from 'rxjs';
import {
  ApprovalDecisionRequest,
  ApprovalStatusDto,
  CheckRunDto,
  CreateReviewCommentRequest,
  CreateSubmissionRequest,
  DraftSkillRequest,
  DraftSkillResponse,
  EvalAttestationResponse,
  ImpactAnalysisDto,
  LiveValidationDto,
  PublishResultDto,
  QualityScoreDto,
  ReviewCommentDto,
  SubmissionDiffDto,
  SubmissionDto,
} from '@tpr/shared/types';
import { AuthService } from '@tpr/shared/auth';
import { API_CONFIG } from '../api.config';
import { SseEventMessage, openAuthorizedSse } from '../sse-client';

@Injectable({ providedIn: 'root' })
export class SubmissionApiService {
  private readonly http = inject(HttpClient);
  private readonly config = inject(API_CONFIG);
  private readonly auth = inject(AuthService);

  private get base(): string {
    return this.config.backendUrl;
  }

  list(state?: string, mine = false): Observable<SubmissionDto[]> {
    let params = new HttpParams().set('mine', String(mine));
    if (state) params = params.set('state', state);
    return this.http.get<SubmissionDto[]>(`${this.base}/api/v1/submissions`, { params });
  }

  get(id: string): Observable<SubmissionDto> {
    return this.http.get<SubmissionDto>(`${this.base}/api/v1/submissions/${id}`);
  }

  create(req: CreateSubmissionRequest): Observable<SubmissionDto> {
    return this.http.post<SubmissionDto>(`${this.base}/api/v1/submissions`, req);
  }

  updateFiles(id: string, files: Record<string, string>): Observable<SubmissionDto> {
    return this.http.put<SubmissionDto>(`${this.base}/api/v1/submissions/${id}/files`, { files });
  }

  submit(id: string): Observable<SubmissionDto> {
    return this.http.post<SubmissionDto>(`${this.base}/api/v1/submissions/${id}/submit`, {});
  }

  withdraw(id: string): Observable<void> {
    return this.http.post<void>(`${this.base}/api/v1/submissions/${id}/withdraw`, {});
  }

  diff(id: string): Observable<SubmissionDiffDto> {
    return this.http.get<SubmissionDiffDto>(`${this.base}/api/v1/submissions/${id}/diff`);
  }

  approvals(id: string): Observable<ApprovalStatusDto> {
    return this.http.get<ApprovalStatusDto>(`${this.base}/api/v1/submissions/${id}/approvals`);
  }

  decide(id: string, req: ApprovalDecisionRequest): Observable<ApprovalStatusDto> {
    return this.http.post<ApprovalStatusDto>(`${this.base}/api/v1/submissions/${id}/decisions`, req);
  }

  comments(id: string): Observable<ReviewCommentDto[]> {
    return this.http.get<ReviewCommentDto[]>(`${this.base}/api/v1/submissions/${id}/comments`);
  }

  addComment(id: string, req: CreateReviewCommentRequest): Observable<ReviewCommentDto> {
    return this.http.post<ReviewCommentDto>(`${this.base}/api/v1/submissions/${id}/comments`, req);
  }

  resolveComment(id: string, commentId: string): Observable<void> {
    return this.http.post<void>(`${this.base}/api/v1/submissions/${id}/comments/${commentId}/resolve`, {});
  }

  draftAi(req: DraftSkillRequest): Observable<DraftSkillResponse> {
    return this.http.post<DraftSkillResponse>(`${this.base}/api/v1/submissions/draft-ai`, req);
  }

  validateLive(skillName: string, files: Record<string, string>): Observable<LiveValidationDto> {
    return this.http.post<LiveValidationDto>(`${this.base}/api/v1/quality/validate`, { skillName, files });
  }

  checks(id: string): Observable<CheckRunDto[]> {
    return this.http.get<CheckRunDto[]>(`${this.base}/api/v1/submissions/${id}/checks`);
  }

  score(id: string): Observable<QualityScoreDto> {
    return this.http.get<QualityScoreDto>(`${this.base}/api/v1/submissions/${id}/score`);
  }

  streamEvents(id: string): Observable<SseEventMessage> {
    return openAuthorizedSse(`${this.base}/api/v1/submissions/${id}/events`, this.auth.getToken());
  }

  recordEvalAttestation(id: string, datasetVersion: string, passed: boolean): Observable<EvalAttestationResponse> {
    return this.http.post<EvalAttestationResponse>(`${this.base}/api/v1/submissions/${id}/eval-attestation`, {
      datasetVersion,
      passed,
    });
  }

  publish(id: string): Observable<PublishResultDto> {
    return this.http.post<PublishResultDto>(`${this.base}/api/v1/submissions/${id}/publish`, {});
  }

  impact(versionId: string): Observable<ImpactAnalysisDto> {
    return this.http.get<ImpactAnalysisDto>(`${this.base}/api/v1/versions/${versionId}/impact`);
  }

  revoke(versionId: string, reason: string, fixedByVersion?: string): Observable<void> {
    return this.http.post<void>(`${this.base}/api/v1/versions/${versionId}/revoke`, {
      reason,
      fixedByVersion: fixedByVersion || null,
    });
  }

  downloadBundle(versionId: string): Observable<Blob> {
    return this.http.get(`${this.base}/api/v1/versions/${versionId}/bundle`, { responseType: 'blob' });
  }
}
