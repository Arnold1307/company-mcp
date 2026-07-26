import { TestBed } from '@angular/core/testing';
import {
  HttpClientTestingModule,
  HttpTestingController,
} from '@angular/common/http/testing';
import { TprItemVersion } from '@tpr/shared/types';
import { VersionService } from './version.service';
import { API_CONFIG } from '../api.config';

describe('VersionService', () => {
  let service: VersionService;
  let httpMock: HttpTestingController;
  const backendUrl = 'http://localhost:8080';
  const itemId = '11111111-1111-4111-8111-111111111111';
  const versionsUrl = `${backendUrl}/api/v1/items/${itemId}/versions`;

  const draft: TprItemVersion = {
    id: '22222222-2222-4222-8222-222222222221',
    versionNumber: '2.0.0',
    channel: 'STABLE',
    lifecycle: 'DRAFT',
    contentType: 'MARKDOWN',
    content: '# draft',
  };

  const published: TprItemVersion = {
    id: '22222222-2222-4222-8222-222222222222',
    versionNumber: '1.0.0',
    channel: 'STABLE',
    lifecycle: 'PUBLISHED',
    contentType: 'MARKDOWN',
    content: '# published',
  };

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [HttpClientTestingModule],
      providers: [VersionService, { provide: API_CONFIG, useValue: { backendUrl } }],
    });
    service = TestBed.inject(VersionService);
    httpMock = TestBed.inject(HttpTestingController);
  });

  afterEach(() => httpMock.verify());

  it('lists the versions of an item', () => {
    let result: TprItemVersion[] | undefined;
    service.list(itemId).subscribe((v) => (result = v));

    const req = httpMock.expectOne(versionsUrl);
    expect(req.request.method).toBe('GET');
    req.flush([draft, published]);

    expect(result).toEqual([draft, published]);
  });

  it('fetches a single version by id', () => {
    service.get(itemId, published.id).subscribe();

    const req = httpMock.expectOne(`${versionsUrl}/${published.id}`);
    expect(req.request.method).toBe('GET');
    req.flush(published);
  });

  it('getPublished picks the PUBLISHED version out of the list', () => {
    let result: TprItemVersion | null | undefined;
    service.getPublished(itemId).subscribe((v) => (result = v));

    httpMock.expectOne(versionsUrl).flush([draft, published]);

    expect(result).toEqual(published);
  });

  it('getPublished yields null when no version is published', () => {
    let result: TprItemVersion | null | undefined = undefined;
    service.getPublished(itemId).subscribe((v) => (result = v));

    httpMock.expectOne(versionsUrl).flush([draft]);

    expect(result).toBeNull();
  });

  it('creates a draft version', () => {
    const payload = {
      versionNumber: '3.0.0',
      contentType: 'MARKDOWN' as const,
      content: '# new',
    };
    service.create(itemId, payload).subscribe();

    const req = httpMock.expectOne(versionsUrl);
    expect(req.request.method).toBe('POST');
    expect(req.request.body).toEqual(payload);
    req.flush({ ...draft, ...payload });
  });

  it.each(['publish', 'deprecate', 'archive'] as const)(
    'PUTs the %s lifecycle transition',
    (action) => {
      service[action](itemId, published.id).subscribe();

      const req = httpMock.expectOne(`${versionsUrl}/${published.id}/${action}`);
      expect(req.request.method).toBe('PUT');
      req.flush(published);
    },
  );
});
