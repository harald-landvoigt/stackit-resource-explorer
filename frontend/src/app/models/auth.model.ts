export interface AuthUser {
  subject: string | null;
  displayName: string | null;
  email: string | null;
}

export interface AuthStatus {
  authEnabled: boolean;
  authenticated: boolean;
  providerName: string | null;
  user: AuthUser | null;
  idleTimeoutSeconds?: number | null;
}

export interface LogoutResponse {
  logoutUrl: string;
}
