import { ApplicationConfig, provideZoneChangeDetection } from '@angular/core';
import { provideRouter, withComponentInputBinding } from '@angular/router';
import { provideHttpClient, withInterceptors, withXhr } from '@angular/common/http';
import { AUTH_CONFIG, authInterceptor } from '@tpr/shared/auth';
import { API_CONFIG } from '@tpr/shared/api';
import { appRoutes } from './app.routes';
import { environment } from '../environments/environment';

export const appConfig: ApplicationConfig = {
  providers: [
    provideZoneChangeDetection({ eventCoalescing: true }),
    provideRouter(appRoutes, withComponentInputBinding()),
    provideHttpClient(withXhr(), withInterceptors([authInterceptor])),
    { provide: AUTH_CONFIG, useValue: environment.auth },
    // The API library shares the backend origin with auth (empty string ⇒
    // same-origin in docker/prod, http://localhost:8080 during `nx serve`).
    { provide: API_CONFIG, useValue: { backendUrl: environment.auth.backendUrl } },
  ],
};
