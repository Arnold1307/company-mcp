import { TestBed } from '@angular/core/testing';
import {
  HttpClientTestingModule,
  HttpTestingController,
} from '@angular/common/http/testing';
import { ModelApproval, RunCost, RunLedgerEntry } from '@tpr/shared/types';
import { GovernanceService } from './governance.service';
import { API_CONFIG } from '../api.config';

describe('GovernanceService', () => {
  let service: GovernanceService;
  let httpMock: HttpTestingController;
  const backendUrl = 'http://localhost:8080';

  const approval: ModelApproval = {
    modelId: 'ollama/llama3',
    displayName: 'Llama 3 (lokal)',
    provider: 'ollama',
    maxClassification: 'RESTRICTED',
    hostingType: 'ON_PREMISE',
    description: 'Lokal betrieben',
    active: true,
  };

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [HttpClientTestingModule],
      providers: [GovernanceService, { provide: API_CONFIG, useValue: { backendUrl } }],
    });
    service = TestBed.inject(GovernanceService);
    httpMock = TestBed.inject(HttpTestingController);
  });

  afterEach(() => httpMock.verify());

  it('lists the registry from GET /api/v1/models/registry', () => {
    let result: ModelApproval[] | undefined;
    service.listRegistry().subscribe((r) => (result = r));

    const req = httpMock.expectOne(`${backendUrl}/api/v1/models/registry`);
    expect(req.request.method).toBe('GET');
    req.flush([approval]);

    expect(result).toEqual([approval]);
  });

  it('saves a registry entry with PUT /api/v1/models/registry', () => {
    service.saveRegistry(approval).subscribe();

    const req = httpMock.expectOne(`${backendUrl}/api/v1/models/registry`);
    expect(req.request.method).toBe('PUT');
    expect(req.request.body).toEqual(approval);
    req.flush(approval);
  });

  it('sends the period as from/to query parameters for the ledger', () => {
    const entry: RunLedgerEntry = {
      laufRef: 'JIRA-1',
      skillHash: null,
      modelId: null,
      dataClassification: null,
      costEur: 0.4,
      createdAt: '2026-11-01T10:00:00Z',
    };
    let result: RunLedgerEntry[] | undefined;
    service.ledger('2026-11-01', '2026-11-05').subscribe((r) => (result = r));

    const req = httpMock.expectOne(
      (r) => r.url === `${backendUrl}/api/v1/analytics/laeufe`,
    );
    expect(req.request.params.get('from')).toBe('2026-11-01');
    expect(req.request.params.get('to')).toBe('2026-11-05');
    req.flush([entry]);

    expect(result).toEqual([entry]);
  });

  it('omits unset period parameters for the cost sums', () => {
    let result: RunCost[] | undefined;
    service.costs().subscribe((r) => (result = r));

    const req = httpMock.expectOne(
      (r) => r.url === `${backendUrl}/api/v1/analytics/kosten`,
    );
    expect(req.request.params.keys()).toEqual([]);
    req.flush([{ laufRef: 'JIRA-1', costEur: 1.5, eventCount: 2 }]);

    expect(result).toEqual([{ laufRef: 'JIRA-1', costEur: 1.5, eventCount: 2 }]);
  });
});
