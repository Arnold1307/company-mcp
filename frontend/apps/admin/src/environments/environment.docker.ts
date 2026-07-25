import { AuthConfig } from '@tpr/shared/auth';

/** A pre-seeded demo account offered for one-click login in demo mode. */
export interface DemoAccount {
  /** Human-readable label shown on the login button (e.g. "Alice (Admin)"). */
  name: string;
  /** The seed PAT token used to authenticate as this account. */
  token: string;
}

/**
 * Docker Compose environment — the stack started by `docker-compose up`.
 *
 * The bundle is served by nginx, which reverse-proxies /api, /oauth2, /login and
 * /mcp to the backend container. Frontend and backend therefore share an origin,
 * so `backendUrl` is empty and no CORS configuration is required.
 *
 * Demo mode stays enabled here: this stack runs the Flyway seed data, so the
 * seed PATs from CLAUDE.md are valid and allow one-click sign-in while
 * evaluating the platform. It is NOT the production configuration — see
 * environment.prod.ts, which ships no seed tokens.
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
  demoModeEnabled: true,
  demoAccounts: [
    { name: 'Alice (Admin)', token: 'ccr_aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa' },
    { name: 'Bob (Editor)', token: 'ccr_bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb' },
    { name: 'Carol (Viewer)', token: 'ccr_cccccccccccccccccccccccccccccccccccccccc' },
  ],
};
