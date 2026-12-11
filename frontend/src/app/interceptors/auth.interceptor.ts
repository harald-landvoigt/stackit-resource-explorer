import { HttpErrorResponse, HttpInterceptorFn } from '@angular/common/http';
import { inject } from '@angular/core';
import { catchError, throwError } from 'rxjs';
import { AuthService } from '../services/auth.service';

export const authInterceptor: HttpInterceptorFn = (req, next) => {
  const authService = inject(AuthService);
  const xhrReq = req.headers.has('X-Requested-With')
    ? req
    : req.clone({ setHeaders: { 'X-Requested-With': 'XMLHttpRequest' } });

  return next(xhrReq).pipe(
    catchError((err: unknown) => {
      if (
        err instanceof HttpErrorResponse &&
        (err.status === 401 || err.status === 499) &&
        !req.url.startsWith('/auth/')
      ) {
        authService.handleUnauthorized();
      }
      return throwError(() => err);
    })
  );
};
