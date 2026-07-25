import { AuthConfig } from '@tpr/shared/auth';

/** A pre-seeded demo account offered for one-click login in demo mode. */
export interface DemoAccount {
  /** Human-readable label shown on the login button (e.g. "Alice (Admin)"). */
  name: string;
  /** The seed PAT token used to authenticate as this account. */
  token: string;
}

/**
 * Production environment. Frontend and backend are served from the same origin
 * (nginx serves this bundle and reverse-proxies the API to the backend), so
 * `backendUrl` is empty and all endpoints are same-origin relative paths.
 *
 * Demo mode is disabled in production: no seed tokens are shipped and the login
 * page never renders the demo-account shortcuts.
 */
export const environment: {
  production: boolean;
  auth: AuthConfig;
  demoModeEnabled: boolean;
  demoAccounts: DemoAccount[];
} = {
  production: true,
  auth: {
    backendUrl: '',
    authorizeUrl: '/oauth2/authorization/entra-id',
    authMeEndpoint: '/api/v1/auth/me',
    logoutEndpoint: '/api/v1/auth/logout',
    patStorageKey: 'tpr_pat_token',
  },
  demoModeEnabled: false,
  demoAccounts: [],
};
