import { Injectable, inject } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { Observable } from 'rxjs';
import { API_CONFIG } from '@tpr/shared/api';
import {
  EvidenceDocument,
  EvidenceDownloadLinks,
  EvidenceReleaseSummary,
} from './evidence.model';

/**
 * REST client for release evidence (`/api/v1/evidence/releases`, WS-06 A-4).
 * Read access is for the AUDITOR role and project members.
 */
@Injectable({ providedIn: 'root' })
export class EvidenceService {
  private readonly http = inject(HttpClient);
  private readonly config = inject(API_CONFIG);

  private get base(): string {
    return `${this.config.backendUrl}/api/v1/evidence/releases`;
  }

  /** All releases with evidence the caller may read. */
  listReleases(): Observable<EvidenceReleaseSummary[]> {
    return this.http.get<EvidenceReleaseSummary[]>(this.base);
  }

  /** The `sdlc-evidence/v1` JSON document of one release. */
  getRelease(releaseId: string): Observable<EvidenceDocument> {
    return this.http.get<EvidenceDocument>(this.releaseUrl(releaseId));
  }

  /** JSON, HTML and PDF download targets of one release. */
  downloadLinks(releaseId: string): EvidenceDownloadLinks {
    const url = this.releaseUrl(releaseId);
    return { json: url, html: `${url}.html`, pdf: `${url}.pdf` };
  }

  private releaseUrl(releaseId: string): string {
    return `${this.base}/${encodeURIComponent(releaseId)}`;
  }
}
