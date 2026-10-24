import { TestBed } from '@angular/core/testing';
import {
  HttpClientTestingModule,
  HttpTestingController,
} from '@angular/common/http/testing';
import {
  CreateTokenRequest,
  CreatedTokenResponse,
  PersonalAccessToken,
} from '@tpr/shared/types';
import { TokenService } from './token.service';
import { API_CONFIG } from '../api.config';

describe('TokenService', () => {
  let service: TokenService;
  let httpMock: HttpTestingController;
  const backendUrl = 'http://localhost:8080';

  const sampleToken: PersonalAccessToken = {
    id: 'tok-1111-2222',
    name: 'CI Token',
    tokenPrefix: 'ccr_live_',
    createdAt: '2026-10-24T12:00:00Z',
    lastUsedAt: null,
    expiresAt: null,
  };

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [HttpClientTestingModule],
      providers: [
        TokenService,
        { provide: API_CONFIG, useValue: { backendUrl } },
      ],
    });
    service = TestBed.inject(TokenService);
    httpMock = TestBed.inject(HttpTestingController);
  });

  afterEach(() => httpMock.verify());

  it('lists tokens from GET /api/v1/tokens', () => {
    let result: PersonalAccessToken[] | undefined;
    service.list().subscribe((tokens) => (result = tokens));

    const req = httpMock.expectOne(`${backendUrl}/api/v1/tokens`);
    expect(req.request.method).toBe('GET');
    req.flush([sampleToken]);

    expect(result).toEqual([sampleToken]);
  });

  it('creates token with POST /api/v1/tokens', () => {
    const payload: CreateTokenRequest = { name: 'New Token' };
    const response: CreatedTokenResponse = {
      ...sampleToken,
      token: 'ccr_live_secret1234567890',
    };

    let result: CreatedTokenResponse | undefined;
    service.create(payload).subscribe((res) => (result = res));

    const req = httpMock.expectOne(`${backendUrl}/api/v1/tokens`);
    expect(req.request.method).toBe('POST');
    expect(req.request.body).toEqual(payload);
    req.flush(response);

    expect(result).toEqual(response);
  });

  it('revokes token with DELETE /api/v1/tokens/{id}', () => {
    let completed = false;
    service.revoke('tok-1111-2222').subscribe(() => (completed = true));

    const req = httpMock.expectOne(`${backendUrl}/api/v1/tokens/tok-1111-2222`);
    expect(req.request.method).toBe('DELETE');
    req.flush(null);

    expect(completed).toBe(true);
  });
});
