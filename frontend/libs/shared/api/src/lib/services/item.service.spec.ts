import { TestBed } from '@angular/core/testing';
import {
  HttpClientTestingModule,
  HttpTestingController,
} from '@angular/common/http/testing';
import { HttpHeaders } from '@angular/common/http';
import { CreateItemPayload, PagedResponse, TprItem, UpdateItemPayload } from '@tpr/shared/types';
import { ItemService } from './item.service';
import { API_CONFIG } from '../api.config';

describe('ItemService', () => {
  let service: ItemService;
  let httpMock: HttpTestingController;
  const backendUrl = 'http://localhost:8080';

  const sampleItem: TprItem = {
    id: '11111111-1111-4111-8111-111111111111',
    name: 'code-review',
    displayName: 'Code Review',
    description: 'Reviews code',
    type: 'TOOL',
    scopeType: 'TENANT',
    scopeId: 'a1a1a1a1-0000-4000-8000-000000000001',
  };

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [HttpClientTestingModule],
      providers: [
        ItemService,
        { provide: API_CONFIG, useValue: { backendUrl } },
      ],
    });
    service = TestBed.inject(ItemService);
    httpMock = TestBed.inject(HttpTestingController);
  });

  afterEach(() => httpMock.verify());

  it('lists items from the backend items endpoint', () => {
    let result: TprItem[] | undefined;
    service.list().subscribe((items) => (result = items));

    const req = httpMock.expectOne(`${backendUrl}/api/v1/items`);
    expect(req.request.method).toBe('GET');
    expect(req.request.params.has('type')).toBe(false);
    expect(req.request.params.has('scope')).toBe(false);
    expect(req.request.params.has('projectSlug')).toBe(false);
    req.flush([sampleItem]);

    expect(result).toEqual([sampleItem]);
  });

  it('passes the type filter as a query parameter', () => {
    service.list('PROMPT').subscribe();

    const req = httpMock.expectOne(
      (r) => r.url === `${backendUrl}/api/v1/items` && r.params.get('type') === 'PROMPT',
    );
    expect(req.request.method).toBe('GET');
    req.flush([]);
  });

  it('passes the scope filter as a query parameter', () => {
    service.list(undefined, 'PROJECT').subscribe();

    const req = httpMock.expectOne(
      (r) => r.url === `${backendUrl}/api/v1/items` && r.params.get('scope') === 'PROJECT',
    );
    expect(req.request.method).toBe('GET');
    expect(req.request.params.has('type')).toBe(false);
    req.flush([]);
  });

  it('passes the projectSlug filter as a query parameter', () => {
    service.list(undefined, undefined, 'demo-shop').subscribe();

    const req = httpMock.expectOne(
      (r) =>
        r.url === `${backendUrl}/api/v1/items` &&
        r.params.get('projectSlug') === 'demo-shop',
    );
    expect(req.request.method).toBe('GET');
    req.flush([]);
  });

  it('passes type, scope and projectSlug together when all provided', () => {
    service.list('TOOL', 'PROJECT', 'demo-shop').subscribe();

    const req = httpMock.expectOne(
      (r) =>
        r.url === `${backendUrl}/api/v1/items` &&
        r.params.get('type') === 'TOOL' &&
        r.params.get('scope') === 'PROJECT' &&
        r.params.get('projectSlug') === 'demo-shop',
    );
    expect(req.request.method).toBe('GET');
    req.flush([]);
  });

  it('listPaged passes page and size and parses headers', () => {
    let pagedResult: PagedResponse<TprItem> | undefined;
    service.listPaged('TOOL', 'TENANT', undefined, 1, 10).subscribe((res) => {
      pagedResult = res;
    });

    const req = httpMock.expectOne(
      (r) =>
        r.url === `${backendUrl}/api/v1/items` &&
        r.params.get('page') === '1' &&
        r.params.get('size') === '10' &&
        r.params.get('type') === 'TOOL' &&
        r.params.get('scope') === 'TENANT'
    );
    expect(req.request.method).toBe('GET');

    const headers = new HttpHeaders({
      'X-Total-Count': '42',
      'X-Total-Pages': '5',
      'X-Page-Number': '1',
      'X-Page-Size': '10',
    });
    req.flush([sampleItem], { headers });

    expect(pagedResult).toBeDefined();
    expect(pagedResult?.items).toEqual([sampleItem]);
    expect(pagedResult?.totalCount).toBe(42);
    expect(pagedResult?.totalPages).toBe(5);
    expect(pagedResult?.page).toBe(1);
    expect(pagedResult?.size).toBe(10);
  });

  it('fetches a single item by id', () => {
    let result: TprItem | undefined;
    service.get(sampleItem.id).subscribe((item) => (result = item));

    const req = httpMock.expectOne(`${backendUrl}/api/v1/items/${sampleItem.id}`);
    expect(req.request.method).toBe('GET');
    req.flush(sampleItem);

    expect(result).toEqual(sampleItem);
  });

  it('creates an item with a POST to the items endpoint', () => {
    const payload: CreateItemPayload = {
      name: 'code-review',
      displayName: 'Code Review',
      description: 'Reviews code',
      type: 'TOOL',
      scopeType: 'TENANT',
      scopeId: 'a1a1a1a1-0000-4000-8000-000000000001',
    };

    let result: TprItem | undefined;
    service.create(payload).subscribe((item) => (result = item));

    const req = httpMock.expectOne(`${backendUrl}/api/v1/items`);
    expect(req.request.method).toBe('POST');
    expect(req.request.body).toEqual(payload);
    req.flush(sampleItem);

    expect(result).toEqual(sampleItem);
  });

  it('updates an item with a PUT to the item endpoint', () => {
    const payload: UpdateItemPayload = {
      displayName: 'Code Review v2',
      description: 'Updated',
    };

    let result: TprItem | undefined;
    service.update(sampleItem.id, payload).subscribe((item) => (result = item));

    const req = httpMock.expectOne(`${backendUrl}/api/v1/items/${sampleItem.id}`);
    expect(req.request.method).toBe('PUT');
    expect(req.request.body).toEqual(payload);
    req.flush({ ...sampleItem, ...payload });

    expect(result?.displayName).toBe('Code Review v2');
  });

  it('deletes an item with a DELETE to the item endpoint', () => {
    let completed = false;
    service.delete(sampleItem.id).subscribe(() => (completed = true));

    const req = httpMock.expectOne(`${backendUrl}/api/v1/items/${sampleItem.id}`);
    expect(req.request.method).toBe('DELETE');
    req.flush(null);

    expect(completed).toBe(true);
  });
});
