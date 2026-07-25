import { TestBed } from '@angular/core/testing';
import {
  HttpClientTestingModule,
  HttpTestingController,
} from '@angular/common/http/testing';
import { TprItem } from '@tpr/shared/types';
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
    enforcement: 'STANDARD',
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

  it('fetches a single item by id', () => {
    let result: TprItem | undefined;
    service.get(sampleItem.id).subscribe((item) => (result = item));

    const req = httpMock.expectOne(`${backendUrl}/api/v1/items/${sampleItem.id}`);
    expect(req.request.method).toBe('GET');
    req.flush(sampleItem);

    expect(result).toEqual(sampleItem);
  });
});
