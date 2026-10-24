import { TestBed } from '@angular/core/testing';
import { HttpClient, provideHttpClient, withInterceptors, withXhr } from '@angular/common/http';
import {
  HttpTestingController,
  provideHttpClientTesting,
} from '@angular/common/http/testing';
import { AUTH_CONFIG, DEFAULT_AUTH_CONFIG } from '../auth.config';
import { AuthService } from '../services/auth.service';
import { authInterceptor } from './auth.interceptor';

describe('authInterceptor', () => {
  let http: HttpClient;
  let httpMock: HttpTestingController;

  beforeEach(() => {
    localStorage.clear();
    TestBed.configureTestingModule({
      providers: [
        AuthService,
        provideHttpClient(withXhr(), withInterceptors([authInterceptor])),
        provideHttpClientTesting(),
        { provide: AUTH_CONFIG, useValue: DEFAULT_AUTH_CONFIG },
      ],
    });
    http = TestBed.inject(HttpClient);
    httpMock = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    httpMock.verify();
    localStorage.clear();
  });

  it('adds a Bearer header when a PAT is stored', () => {
    TestBed.inject(AuthService).setToken('ccr_secret');
    http.get('/api/v1/items').subscribe();
    const req = httpMock.expectOne('/api/v1/items');
    expect(req.request.headers.get('Authorization')).toBe('Bearer ccr_secret');
    expect(req.request.withCredentials).toBe(true);
    req.flush([]);
  });

  it('sends credentials but no Authorization header when no PAT is stored', () => {
    http.get('/api/v1/items').subscribe();
    const req = httpMock.expectOne('/api/v1/items');
    expect(req.request.headers.has('Authorization')).toBe(false);
    expect(req.request.withCredentials).toBe(true);
    req.flush([]);
  });

  it('still sends the Authorization header for API paths that merely contain an auth-flow segment', () => {
    TestBed.inject(AuthService).setToken('ccr_secret');
    http.get('/api/v1/items/oauth2/export').subscribe();
    const req = httpMock.expectOne('/api/v1/items/oauth2/export');
    expect(req.request.headers.get('Authorization')).toBe('Bearer ccr_secret');
    req.flush([]);
  });

  it('skips the Authorization header for absolute OAuth2 login-flow URLs', () => {
    TestBed.inject(AuthService).setToken('ccr_secret');
    http.get('http://localhost:8080/oauth2/authorization/entra-id').subscribe();
    const req = httpMock.expectOne('http://localhost:8080/oauth2/authorization/entra-id');
    expect(req.request.headers.has('Authorization')).toBe(false);
    req.flush({});
  });

  it('skips the Authorization header for OAuth2 login-flow endpoints', () => {
    TestBed.inject(AuthService).setToken('ccr_secret');
    http.get('/oauth2/authorization/entra-id').subscribe();
    const req = httpMock.expectOne('/oauth2/authorization/entra-id');
    expect(req.request.headers.has('Authorization')).toBe(false);
    req.flush({});
  });
});
