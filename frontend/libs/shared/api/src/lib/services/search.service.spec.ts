import { TestBed } from '@angular/core/testing';
import {
  HttpClientTestingModule,
  HttpTestingController,
} from '@angular/common/http/testing';
import { SearchHit } from '@tpr/shared/types';
import { SearchService } from './search.service';
import { API_CONFIG } from '../api.config';

describe('SearchService', () => {
  let service: SearchService;
  let httpMock: HttpTestingController;
  const backendUrl = 'http://localhost:8080';

  const sampleHit: SearchHit = {
    itemId: 'item-123',
    versionId: 'ver-456',
    itemName: 'code-review',
    score: 0.95,
    snippet: 'Performs static analysis...',
  };

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [HttpClientTestingModule],
      providers: [
        SearchService,
        { provide: API_CONFIG, useValue: { backendUrl } },
      ],
    });
    service = TestBed.inject(SearchService);
    httpMock = TestBed.inject(HttpTestingController);
  });

  afterEach(() => httpMock.verify());

  it('searches with query parameter', () => {
    let result: SearchHit[] | undefined;
    service.search('review').subscribe((hits) => (result = hits));

    const req = httpMock.expectOne(
      (r) =>
        r.url === `${backendUrl}/api/v1/search` &&
        r.params.get('q') === 'review' &&
        r.params.get('limit') === '10',
    );
    expect(req.request.method).toBe('GET');
    req.flush([sampleHit]);

    expect(result).toEqual([sampleHit]);
  });

  it('passes projectSlug when provided', () => {
    service.search('review', 'demo-shop', 5).subscribe();

    const req = httpMock.expectOne(
      (r) =>
        r.url === `${backendUrl}/api/v1/search` &&
        r.params.get('q') === 'review' &&
        r.params.get('projectSlug') === 'demo-shop' &&
        r.params.get('limit') === '5',
    );
    expect(req.request.method).toBe('GET');
    req.flush([]);
  });
});
