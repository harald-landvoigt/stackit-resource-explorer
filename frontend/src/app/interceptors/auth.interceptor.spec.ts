import { TestBed } from '@angular/core/testing';
import { HttpClient, provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { vi } from 'vitest';
import { authInterceptor } from './auth.interceptor';
import { AuthService } from '../services/auth.service';

describe('authInterceptor', () => {
  let http: HttpClient;
  let httpMock: HttpTestingController;
  let authService: AuthService;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        AuthService,
        provideHttpClient(withInterceptors([authInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    http = TestBed.inject(HttpClient);
    httpMock = TestBed.inject(HttpTestingController);
    authService = TestBed.inject(AuthService);
  });

  afterEach(() => {
    httpMock.verify();
  });

  it('should attach X-Requested-With header and handle 401 on /resources', () => {
    const unauthSpy = vi.spyOn(authService, 'handleUnauthorized');
    let capturedStatus = 0;

    http.get('/resources').subscribe({
      error: (err) => {
        capturedStatus = err.status;
      },
    });

    const req = httpMock.expectOne('/resources');
    expect(req.request.headers.get('X-Requested-With')).toBe('XMLHttpRequest');
    req.flush({ error: 'Authentication required' }, { status: 401, statusText: 'Unauthorized' });

    expect(capturedStatus).toBe(401);
    expect(unauthSpy).toHaveBeenCalledTimes(1);
  });

  it('should handle 499 on /resources without triggering on /auth/me', () => {
    const unauthSpy = vi.spyOn(authService, 'handleUnauthorized');

    http.get('/auth/me').subscribe({ error: () => {} });
    const meReq = httpMock.expectOne('/auth/me');
    meReq.flush({}, { status: 401, statusText: 'Unauthorized' });
    expect(unauthSpy).not.toHaveBeenCalled();

    http.get('/resources/billing-summary').subscribe({ error: () => {} });
    const billingReq = httpMock.expectOne('/resources/billing-summary');
    billingReq.flush({}, { status: 499, statusText: 'Session Expired' });
    expect(unauthSpy).toHaveBeenCalledTimes(1);
  });
});
