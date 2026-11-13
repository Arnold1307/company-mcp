import { TestBed } from '@angular/core/testing';
import {
  HttpClientTestingModule,
  HttpTestingController,
} from '@angular/common/http/testing';
import { API_CONFIG } from '@tpr/shared/api';
import { EvidenceDocument, EvidenceReleaseSummary } from './evidence.model';
import { EvidenceService } from './evidence.service';

describe('EvidenceService', () => {
  let service: EvidenceService;
  let httpMock: HttpTestingController;
  const backendUrl = 'http://localhost:8080';
  const base = `${backendUrl}/api/v1/evidence/releases`;

  const summary: EvidenceReleaseSummary = {
    releaseId: 'REL-1',
    projectSlug: 'demo-shop',
    status: 'complete',
    builtAt: '2026-11-14T09:00:00Z',
  };

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [HttpClientTestingModule],
      providers: [EvidenceService, { provide: API_CONFIG, useValue: { backendUrl } }],
    });
    service = TestBed.inject(EvidenceService);
    httpMock = TestBed.inject(HttpTestingController);
  });

  afterEach(() => httpMock.verify());

  it('lists the releases from GET /api/v1/evidence/releases', () => {
    let result: EvidenceReleaseSummary[] | undefined;
    service.listReleases().subscribe((r) => (result = r));

    const req = httpMock.expectOne(base);
    expect(req.request.method).toBe('GET');
    req.flush([summary]);

    expect(result).toEqual([summary]);
  });

  it('fetches the JSON document of one release', () => {
    const doc = { schema_version: 'sdlc-evidence/v1', status: 'complete' } as EvidenceDocument;
    let result: EvidenceDocument | undefined;
    service.getRelease('REL-1').subscribe((d) => (result = d));

    const req = httpMock.expectOne(`${base}/REL-1`);
    expect(req.request.method).toBe('GET');
    req.flush(doc);

    expect(result).toEqual(doc);
  });

  it('builds the JSON, HTML and PDF download links of a release', () => {
    expect(service.downloadLinks('REL-1')).toEqual({
      json: `${base}/REL-1`,
      html: `${base}/REL-1.html`,
      pdf: `${base}/REL-1.pdf`,
    });
  });

  it('encodes the release id in the download links', () => {
    expect(service.downloadLinks('REL 2/x').json).toBe(`${base}/REL%202%2Fx`);
  });
});
