import { AuthConfig } from '@tpr/shared/auth';

/**
 * Development environment. During `nx serve` the Angular dev-server proxies
 * (or the browser talks directly) to the Spring Boot backend on :8080.
 */
export const environment: {
  production: boolean;
  auth: AuthConfig;
} = {
  production: false,
  auth: {
    backendUrl: 'http://localhost:8080',
    authorizeUrl: '/oauth2/authorization/entra-id',
    authMeEndpoint: '/api/v1/auth/me',
    logoutEndpoint: '/api/v1/auth/logout',
    patStorageKey: 'tpr_pat_token',
  },
};
