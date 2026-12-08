import { Injectable, computed, inject, signal } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { Observable, tap } from 'rxjs';
import { AuthStatus, LogoutResponse } from '../models/auth.model';

@Injectable({
  providedIn: 'root',
})
export class AuthService {
  private readonly http = inject(HttpClient);

  readonly authStatus = signal<AuthStatus | null>(null);
  readonly authChecked = signal<boolean>(false);
  readonly sessionExpired = signal<boolean>(false);

  readonly isAuthEnabled = computed(() => this.authStatus()?.authEnabled === true);
  readonly isAuthenticated = computed(() => this.authStatus()?.authenticated === true);
  readonly requiresLogin = computed(() => {
    const status = this.authStatus();
    return !!status && status.authEnabled && !status.authenticated;
  });
  readonly currentUser = computed(() => this.authStatus()?.user ?? null);
  readonly providerName = computed(() => this.authStatus()?.providerName || 'Single Sign-On');

  loadAuthStatus(): Observable<AuthStatus> {
    return this.http.get<AuthStatus>('/auth/me').pipe(
      tap({
        next: (status) => {
          this.authStatus.set(status);
          this.authChecked.set(true);
          if (status.authenticated) {
            this.sessionExpired.set(false);
          }
        },
        error: () => {
          this.authChecked.set(true);
        },
      })
    );
  }

  buildLoginUrl(returnTo?: string): string {
    const target = returnTo ?? (typeof window !== 'undefined' && window.location
      ? `${window.location.pathname || '/'}${window.location.search || ''}`
      : '/');
    return `/auth/login?returnTo=${encodeURIComponent(target)}`;
  }

  login(returnTo?: string): void {
    this.redirectBrowser(this.buildLoginUrl(returnTo));
  }

  logout(): void {
    this.http.post<LogoutResponse>('/auth/logout', {}).subscribe({
      next: (res) => {
        this.authStatus.update((curr) => (curr ? { ...curr, authenticated: false, user: null } : null));
        this.sessionExpired.set(false);
        this.redirectBrowser(res?.logoutUrl || '/');
      },
      error: () => {
        this.redirectBrowser('/');
      },
    });
  }

  handleUnauthorized(): void {
    const curr = this.authStatus();
    if (!curr || !curr.authEnabled) {
      return;
    }
    this.sessionExpired.set(true);
    this.authStatus.set({ ...curr, authenticated: false, user: null });
  }

  redirectBrowser(url: string): void {
    if (typeof window !== 'undefined' && window.location) {
      window.location.assign(url);
    }
  }
}
