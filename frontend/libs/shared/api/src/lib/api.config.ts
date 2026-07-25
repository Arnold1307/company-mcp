import { InjectionToken } from '@angular/core';

/**
 * Runtime configuration for the shared API library.
 *
 * Like the auth library, `@tpr/shared/api` is app-agnostic and must not import an
 * application's `environment.ts`. The hosting app provides the concrete
 * {@link ApiConfig} via the {@link API_CONFIG} injection token (see `app.config.ts`).
 */
export interface ApiConfig {
  /**
   * Absolute base URL of the Spring Boot backend, e.g. `http://localhost:8080`
   * during `nx serve`. An empty string means "same origin" (production, where the
   * Angular bundle is packaged into the Spring Boot JAR).
   */
  backendUrl: string;
}

export const DEFAULT_API_CONFIG: ApiConfig = { backendUrl: '' };

export const API_CONFIG = new InjectionToken<ApiConfig>('API_CONFIG', {
  providedIn: 'root',
  factory: () => DEFAULT_API_CONFIG,
});
