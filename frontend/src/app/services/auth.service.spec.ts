import { TestBed } from '@angular/core/testing';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideHttpClient } from '@angular/common/http';
import { vi } from 'vitest';
import { AuthService } from './auth.service';
import { AuthStatus } from '../models/auth.model';

describe('AuthService', () => {
  let service: AuthService;
  let httpMock: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [AuthService, provideHttpClient(), provideHttpClientTesting()],
    });
    service = TestBed.inject(AuthService);
    httpMock = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    service.stopIdleTimer();
    vi.useRealTimers();
    httpMock.verify();
  });

  it('should load auth status from /auth/me and update computed signals', () => {
    const status: AuthStatus = {
      authEnabled: true,
      authenticated: false,
      providerName: 'Keycloak',
      user: null,
    };

    service.loadAuthStatus().subscribe((res) => {
      expect(res).toEqual(status);
    });

    const req = httpMock.expectOne('/auth/me');
    expect(req.request.method).toBe('GET');
    req.flush(status);

    expect(service.authChecked()).toBe(true);
    expect(service.isAuthEnabled()).toBe(true);
    expect(service.isAuthenticated()).toBe(false);
    expect(service.requiresLogin()).toBe(true);
    expect(service.providerName()).toBe('Keycloak');
  });

  it('should encode deep-link returnTo when starting login', () => {
    const redirectSpy = vi.spyOn(service, 'redirectBrowser').mockImplementation(() => {});
    service.login('/?q=ske&type=Kubernetes+Clusters');
    expect(redirectSpy).toHaveBeenCalledWith(
      '/auth/login?returnTo=%2F%3Fq%3Dske%26type%3DKubernetes%2BClusters'
    );
  });

  it('should call POST /auth/logout and redirect to logoutUrl', () => {
    service.authStatus.set({
      authEnabled: true,
      authenticated: true,
      providerName: 'AWS Cognito',
      user: { subject: 'u-1', displayName: 'User One', email: 'u@example.com' },
    });
    const redirectSpy = vi.spyOn(service, 'redirectBrowser').mockImplementation(() => {});

    service.logout();

    const req = httpMock.expectOne('/auth/logout');
    expect(req.request.method).toBe('POST');
    req.flush({ logoutUrl: 'https://auth.example.com/logout?logout_uri=https%3A%2F%2Fapp.example.com%2F' });

    expect(service.isAuthenticated()).toBe(false);
    expect(redirectSpy).toHaveBeenCalledWith(
      'https://auth.example.com/logout?logout_uri=https%3A%2F%2Fapp.example.com%2F'
    );
  });

  it('should mark sessionExpired when handleUnauthorized is triggered while auth is enabled', () => {
    service.authStatus.set({
      authEnabled: true,
      authenticated: true,
      providerName: 'Keycloak',
      user: { subject: 'u-1', displayName: 'User One', email: 'u@example.com' },
    });

    service.handleUnauthorized();

    expect(service.sessionExpired()).toBe(true);
    expect(service.isAuthenticated()).toBe(false);
    expect(service.requiresLogin()).toBe(true);
  });

  it('should automatically log out after configured inactivity timeout', () => {
    vi.useFakeTimers();
    const redirectSpy = vi.spyOn(service, 'redirectBrowser').mockImplementation(() => {});

    service.loadAuthStatus().subscribe();
    httpMock.expectOne('/auth/me').flush({
      authEnabled: true,
      authenticated: true,
      providerName: 'Keycloak',
      user: { subject: 'u-1', displayName: 'User One', email: 'u@example.com' },
      idleTimeoutSeconds: 60,
    });

    vi.advanceTimersByTime(59_000);
    httpMock.expectNone('/auth/logout');

    vi.advanceTimersByTime(1_000);
    const logoutReq = httpMock.expectOne('/auth/logout');
    expect(logoutReq.request.method).toBe('POST');
    logoutReq.flush({ logoutUrl: 'https://sso.example.com/logout' });

    expect(service.sessionExpired()).toBe(true);
    expect(service.isAuthenticated()).toBe(false);
    expect(redirectSpy).toHaveBeenCalledWith('https://sso.example.com/logout');
  });

  it('should reset inactivity timer on user activity', () => {
    vi.useFakeTimers();
    const redirectSpy = vi.spyOn(service, 'redirectBrowser').mockImplementation(() => {});

    service.loadAuthStatus().subscribe();
    httpMock.expectOne('/auth/me').flush({
      authEnabled: true,
      authenticated: true,
      providerName: 'Keycloak',
      user: { subject: 'u-1', displayName: 'User One', email: 'u@example.com' },
      idleTimeoutSeconds: 60,
    });

    vi.advanceTimersByTime(45_000);
    window.dispatchEvent(new Event('keydown'));

    vi.advanceTimersByTime(45_000);
    httpMock.expectNone('/auth/logout');

    vi.advanceTimersByTime(15_000);
    const logoutReq = httpMock.expectOne('/auth/logout');
    logoutReq.flush({ logoutUrl: '/' });
    expect(redirectSpy).toHaveBeenCalledWith('/');
  });

  it('should not start inactivity timer when idleTimeoutSeconds is null or disabled', () => {
    vi.useFakeTimers();

    service.loadAuthStatus().subscribe();
    httpMock.expectOne('/auth/me').flush({
      authEnabled: true,
      authenticated: true,
      providerName: 'Keycloak',
      user: { subject: 'u-1', displayName: 'User One', email: 'u@example.com' },
      idleTimeoutSeconds: null,
    });

    vi.advanceTimersByTime(3_600_000);
    httpMock.expectNone('/auth/logout');
  });
});
