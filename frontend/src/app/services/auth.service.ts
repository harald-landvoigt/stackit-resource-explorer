import { Injectable, OnDestroy, computed, inject, signal } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { Observable, tap } from 'rxjs';
import { AuthStatus, LogoutResponse } from '../models/auth.model';

const DEFAULT_IDLE_TIMEOUT_SECONDS = 1800;
const ACTIVITY_RESET_THROTTLE_MS = 1000;
const USER_ACTIVITY_EVENTS: ReadonlyArray<keyof WindowEventMap> = [
  'pointerdown',
  'keydown',
  'mousemove',
  'wheel',
  'touchstart',
];

@Injectable({
  providedIn: 'root',
})
export class AuthService implements OnDestroy {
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

  private idleTimeoutId: ReturnType<typeof setTimeout> | null = null;
  private idleTimeoutMs = 0;
  private lastActivityAt = 0;
  private lastTimerScheduleAt = 0;
  private idleMonitoringActive = false;

  private readonly activityListener = (): void => {
    this.recordUserActivity();
  };

  private readonly visibilityListener = (): void => {
    if (typeof document !== 'undefined' && document.visibilityState === 'visible') {
      this.checkIdleExpiry();
    }
  };

  loadAuthStatus(): Observable<AuthStatus> {
    return this.http.get<AuthStatus>('/auth/me').pipe(
      tap({
        next: (status) => {
          this.authStatus.set(status);
          this.authChecked.set(true);
          if (status.authenticated) {
            this.sessionExpired.set(false);
          }
          this.syncIdleTimer(status);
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

  logout(expired = false): void {
    this.stopIdleTimer();
    this.http.post<LogoutResponse>('/auth/logout', {}).subscribe({
      next: (res) => {
        this.authStatus.update((curr) => (curr ? { ...curr, authenticated: false, user: null } : null));
        this.sessionExpired.set(expired);
        this.redirectBrowser(res?.logoutUrl || '/');
      },
      error: () => {
        this.authStatus.update((curr) => (curr ? { ...curr, authenticated: false, user: null } : null));
        this.sessionExpired.set(expired);
        this.redirectBrowser('/');
      },
    });
  }

  handleUnauthorized(): void {
    this.stopIdleTimer();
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

  stopIdleTimer(): void {
    if (this.idleTimeoutId !== null) {
      clearTimeout(this.idleTimeoutId);
      this.idleTimeoutId = null;
    }
    if (this.idleMonitoringActive) {
      this.idleMonitoringActive = false;
      if (typeof window !== 'undefined') {
        for (const eventName of USER_ACTIVITY_EVENTS) {
          window.removeEventListener(eventName, this.activityListener);
        }
      }
      if (typeof document !== 'undefined') {
        document.removeEventListener('visibilitychange', this.visibilityListener);
      }
    }
    this.idleTimeoutMs = 0;
  }

  ngOnDestroy(): void {
    this.stopIdleTimer();
  }

  private syncIdleTimer(status: AuthStatus): void {
    if (!status.authEnabled || !status.authenticated) {
      this.stopIdleTimer();
      return;
    }
    const configuredSeconds = status.idleTimeoutSeconds === undefined
      ? DEFAULT_IDLE_TIMEOUT_SECONDS
      : status.idleTimeoutSeconds;
    if (configuredSeconds === null || configuredSeconds <= 0) {
      this.stopIdleTimer();
      return;
    }
    this.startIdleTimer(configuredSeconds * 1000);
  }

  private startIdleTimer(timeoutMs: number): void {
    this.stopIdleTimer();
    if (typeof window === 'undefined' || timeoutMs <= 0) {
      return;
    }
    this.idleTimeoutMs = timeoutMs;
    this.lastActivityAt = Date.now();
    this.lastTimerScheduleAt = this.lastActivityAt;
    this.idleMonitoringActive = true;

    for (const eventName of USER_ACTIVITY_EVENTS) {
      window.addEventListener(eventName, this.activityListener, { passive: true });
    }
    if (typeof document !== 'undefined') {
      document.addEventListener('visibilitychange', this.visibilityListener);
    }
    this.scheduleIdleCheck(timeoutMs);
  }

  private recordUserActivity(): void {
    if (!this.idleMonitoringActive || this.idleTimeoutMs <= 0) {
      return;
    }
    const now = Date.now();
    this.lastActivityAt = now;
    if (now - this.lastTimerScheduleAt >= ACTIVITY_RESET_THROTTLE_MS) {
      this.lastTimerScheduleAt = now;
      this.scheduleIdleCheck(this.idleTimeoutMs);
    }
  }

  private scheduleIdleCheck(delayMs: number): void {
    if (this.idleTimeoutId !== null) {
      clearTimeout(this.idleTimeoutId);
    }
    this.idleTimeoutId = setTimeout(() => {
      this.checkIdleExpiry();
    }, Math.max(0, delayMs));
  }

  private checkIdleExpiry(): void {
    if (!this.idleMonitoringActive || this.idleTimeoutMs <= 0) {
      return;
    }
    const elapsed = Date.now() - this.lastActivityAt;
    if (elapsed >= this.idleTimeoutMs) {
      this.logout(true);
    } else {
      this.scheduleIdleCheck(this.idleTimeoutMs - elapsed);
    }
  }
}
