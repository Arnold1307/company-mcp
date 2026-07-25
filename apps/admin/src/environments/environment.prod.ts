import { AuthConfig } from '@tpr/shared/auth';

/**
 * Production environment. Frontend and backend are served from the same origin
 * (the Angular bundle is packaged into the Spring Boot JAR), so `backendUrl` is
 * empty and all endpoints are same-origin relative paths.
 */
export const environment: {
  production: boolean;
  auth: AuthConfig;
} = {
  production: true,
  auth: {
    backendUrl: '',
    authorizeUrl: '/oauth2/authorization/entra-id',
    authMeEndpoint: '/api/v1/auth/me',
    logoutEndpoint: '/api/v1/auth/logout',
    patStorageKey: 'tpr_pat_token',
  },
};
