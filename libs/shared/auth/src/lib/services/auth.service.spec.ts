import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import {
  HttpTestingController,
  provideHttpClientTesting,
} from '@angular/common/http/testing';
import { AUTH_CONFIG, DEFAULT_AUTH_CONFIG } from '../auth.config';
import { AuthService } from './auth.service';

describe('AuthService', () => {
  let service: AuthService;
  let httpMock: HttpTestingController;
  const cfg = DEFAULT_AUTH_CONFIG;

  beforeEach(() => {
    localStorage.clear();
    TestBed.configureTestingModule({
      providers: [
        AuthService,
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: AUTH_CONFIG, useValue: cfg },
      ],
    });
    service = TestBed.inject(AuthService);
    httpMock = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    httpMock.verify();
    localStorage.clear();
  });

  it('starts unauthenticated when no token is stored', () => {
    expect(service.isAuthenticated()).toBe(false);
    expect(service.getToken()).toBeNull();
  });

  it('setToken persists the PAT and flips authentication state', (done) => {
    service.setToken('ccr_test');
    expect(service.getToken()).toBe('ccr_test');
    expect(localStorage.getItem(cfg.patStorageKey)).toBe('ccr_test');
    service.isAuthenticated$().subscribe((v) => {
      expect(v).toBe(true);
      done();
    });
  });

  it('checkSession resolves true and marks authenticated on 200', (done) => {
    service.checkSession().subscribe((ok) => {
      expect(ok).toBe(true);
      expect(service.isAuthenticated()).toBe(true);
      done();
    });
    const req = httpMock.expectOne(cfg.backendUrl + cfg.authMeEndpoint);
    expect(req.request.withCredentials).toBe(true);
    req.flush({ authType: 'OIDC' });
  });

  it('checkSession resolves false on 401', (done) => {
    service.checkSession().subscribe((ok) => {
      expect(ok).toBe(false);
      expect(service.isAuthenticated()).toBe(false);
      done();
    });
    httpMock
      .expectOne(cfg.backendUrl + cfg.authMeEndpoint)
      .flush(null, { status: 401, statusText: 'Unauthorized' });
  });

  it('logout clears the token and hits the backend logout endpoint', (done) => {
    service.setToken('ccr_test');
    service.logout().subscribe(() => {
      expect(service.getToken()).toBeNull();
      expect(service.isAuthenticated()).toBe(false);
      done();
    });
    const req = httpMock.expectOne(cfg.backendUrl + cfg.logoutEndpoint);
    expect(req.request.method).toBe('POST');
    req.flush({});
  });

  it('logout clears local state even if the backend call fails', (done) => {
    service.setToken('ccr_test');
    service.logout().subscribe(() => {
      expect(service.getToken()).toBeNull();
      expect(service.isAuthenticated()).toBe(false);
      done();
    });
    httpMock
      .expectOne(cfg.backendUrl + cfg.logoutEndpoint)
      .flush(null, { status: 500, statusText: 'Server Error' });
  });

  it('loginWithOAuth2 redirects the browser to the backend authorize endpoint', () => {
    const hrefSpy = jest.fn();
    const originalLocation = window.location;
    Object.defineProperty(window, 'location', {
      configurable: true,
      value: {
        get href() {
          return '';
        },
        set href(value: string) {
          hrefSpy(value);
        },
      },
    });

    service.loginWithOAuth2();

    Object.defineProperty(window, 'location', {
      configurable: true,
      value: originalLocation,
    });
    expect(hrefSpy).toHaveBeenCalledWith(cfg.backendUrl + cfg.authorizeUrl);
  });
});
