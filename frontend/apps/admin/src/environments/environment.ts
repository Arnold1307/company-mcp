import { AuthConfig } from '@tpr/shared/auth';

/** A pre-seeded demo account offered for one-click login in demo mode. */
export interface DemoAccount {
  /** Human-readable label shown on the login button (e.g. "Alice (Admin)"). */
  name: string;
  /** The seed PAT token used to authenticate as this account. */
  token: string;
}

/**
 * Development environment. During `nx serve` the Angular dev-server proxies
 * /api, /oauth2, /login and /mcp to the Spring Boot backend on :8080 (proxy.conf.json).
 * `backendUrl` stays empty so requests are same-origin, which keeps the XSRF cookie flow working.
 *
 * Demo mode is enabled here so the login page can offer one-click sign-in with
 * the seed accounts from CLAUDE.md — no OAuth2 round-trip required.
 */
export const environment: {
  production: boolean;
  auth: AuthConfig;
  demoModeEnabled: boolean;
  demoAccounts: DemoAccount[];
} = {
  production: false,
  auth: {
    backendUrl: '',
    authorizeUrl: '/oauth2/authorization/entra-id',
    authMeEndpoint: '/api/v1/auth/me',
    logoutEndpoint: '/api/v1/auth/logout',
    patStorageKey: 'tpr_pat_token',
  },
  demoModeEnabled: true,
  demoAccounts: [
    { name: 'Alice (Admin)', token: 'ccr_aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa' },
    { name: 'Bob (Editor)', token: 'ccr_bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb' },
    { name: 'Carol (Viewer)', token: 'ccr_cccccccccccccccccccccccccccccccccccccccc' },
  ],
};
