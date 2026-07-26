import { TestBed } from '@angular/core/testing';
import {
  HttpClientTestingModule,
  HttpTestingController,
} from '@angular/common/http/testing';
import { Subscription } from '@tpr/shared/types';
import { SubscriptionService } from './subscription.service';
import { API_CONFIG } from '../api.config';

describe('SubscriptionService', () => {
  let service: SubscriptionService;
  let httpMock: HttpTestingController;
  const backendUrl = 'http://localhost:8080';
  const listUrl = `${backendUrl}/api/v1/subscriptions`;
  const itemId = '11111111-1111-4111-8111-111111111111';
  const itemUrl = `${backendUrl}/api/v1/items/${itemId}/subscription`;

  const optedIn: Subscription = {
    id: '33333333-3333-4333-8333-333333333331',
    itemId,
    optedIn: true,
  };
  const other: Subscription = {
    id: '33333333-3333-4333-8333-333333333332',
    itemId: '99999999-9999-4999-8999-999999999999',
    optedIn: false,
  };

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [HttpClientTestingModule],
      providers: [
        SubscriptionService,
        { provide: API_CONFIG, useValue: { backendUrl } },
      ],
    });
    service = TestBed.inject(SubscriptionService);
    httpMock = TestBed.inject(HttpTestingController);
  });

  afterEach(() => httpMock.verify());

  it("lists the user's subscriptions", () => {
    let result: Subscription[] | undefined;
    service.list().subscribe((s) => (result = s));

    const req = httpMock.expectOne(listUrl);
    expect(req.request.method).toBe('GET');
    req.flush([optedIn, other]);

    expect(result).toEqual([optedIn, other]);
  });

  it('getForItem finds the record for one item', () => {
    let result: Subscription | null | undefined;
    service.getForItem(itemId).subscribe((s) => (result = s));

    httpMock.expectOne(listUrl).flush([other, optedIn]);

    expect(result).toEqual(optedIn);
  });

  it('getForItem yields null when the item has no record', () => {
    let result: Subscription | null | undefined = undefined;
    service.getForItem(itemId).subscribe((s) => (result = s));

    httpMock.expectOne(listUrl).flush([other]);

    expect(result).toBeNull();
  });

  it('PUTs the optedIn flag when setting a subscription', () => {
    service.set(itemId, true).subscribe();

    const req = httpMock.expectOne(itemUrl);
    expect(req.request.method).toBe('PUT');
    expect(req.request.body).toEqual({ optedIn: true });
    req.flush(optedIn);
  });

  it('optIn and optOut send the matching flag', () => {
    service.optIn(itemId).subscribe();
    const inReq = httpMock.expectOne(itemUrl);
    expect(inReq.request.body).toEqual({ optedIn: true });
    inReq.flush(optedIn);

    service.optOut(itemId).subscribe();
    const outReq = httpMock.expectOne(itemUrl);
    expect(outReq.request.body).toEqual({ optedIn: false });
    outReq.flush({ ...optedIn, optedIn: false });
  });

  it('DELETEs the subscription record', () => {
    service.remove(itemId).subscribe();

    const req = httpMock.expectOne(itemUrl);
    expect(req.request.method).toBe('DELETE');
    req.flush(null);
  });
});
