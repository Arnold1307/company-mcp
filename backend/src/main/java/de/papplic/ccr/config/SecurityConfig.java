package de.papplic.ccr.config;

import de.papplic.ccr.iam.PatAuthenticationConverter;
import de.papplic.ccr.iam.PatAuthenticationManager;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.web.reactive.EnableWebFluxSecurity;
import org.springframework.security.config.web.server.SecurityWebFiltersOrder;
import org.springframework.security.config.web.server.ServerHttpSecurity;
import org.springframework.security.oauth2.client.web.server.ServerOAuth2AuthorizationRequestResolver;
import org.springframework.security.web.server.SecurityWebFilterChain;
import org.springframework.security.web.server.authentication.AuthenticationWebFilter;
import org.springframework.security.web.server.authentication.HttpStatusServerEntryPoint;

@Configuration
@EnableWebFluxSecurity
public class SecurityConfig {

    @Bean
    SecurityWebFilterChain securityWebFilterChain(ServerHttpSecurity http,
                                                  PatAuthenticationManager authManager,
                                                  ServerOAuth2AuthorizationRequestResolver authorizationRequestResolver) {
        AuthenticationWebFilter authFilter = new AuthenticationWebFilter(authManager);
        authFilter.setServerAuthenticationConverter(new PatAuthenticationConverter());

        return http
                .csrf(ServerHttpSecurity.CsrfSpec::disable)
                .httpBasic(ServerHttpSecurity.HttpBasicSpec::disable)
                .formLogin(ServerHttpSecurity.FormLoginSpec::disable)
                .authorizeExchange(exchanges -> exchanges
                        .pathMatchers("/mcp/**").permitAll()
                        // OAuth2 authorization-code endpoints must be reachable
                        // unauthenticated so the browser can start/finish the flow.
                        .pathMatchers("/oauth2/**", "/login/**").permitAll()
                        // Swagger UI and API docs are public
                        .pathMatchers("/swagger-ui.html", "/swagger-ui/**",
                                "/api-docs", "/api-docs/**", "/webjars/**").permitAll()
                        // Inbound webhook sync from KANON
                        .pathMatchers("/api/v1/catalog/sync", "/api/v1/items/sync-from-kanon").permitAll()
                        // Comparisons endpoint is guarded by ServiceTokenGuard (X-Company-Mcp-Token)
                        .pathMatchers("/api/v1/models/comparisons").permitAll()
                        // Cost reporting is written by the agent runtime and guarded by ServiceTokenGuard
                        .pathMatchers(HttpMethod.POST, "/api/v1/analytics/kosten").permitAll()
                        // sdlc-event/v1 intake from service senders, guarded by ServiceTokenGuard (WS-06 T2)
                        .pathMatchers(HttpMethod.POST, "/api/v1/events").permitAll()
                        // Alertmanager-Webhook (WS-23 T4, A-4): kein PAT, ServiceTokenGuard regelt den Zugriff
                        .pathMatchers(HttpMethod.POST, "/api/v1/incidents/webhook").permitAll()
                        .pathMatchers("/api/**").authenticated()
                        .anyExchange().permitAll())
                // OAuth2 / OIDC login (Entra ID). The reactive oauth2Login filter runs at
                // the AUTHENTICATION order and handles /oauth2/authorization/entra-id and
                // /login/oauth2/code/entra-id. The PAT filter is added *after* it so an
                // established OAuth2 session takes precedence, while token-based API calls
                // still authenticate via the PAT converter.
                .oauth2Login(oauth2 -> oauth2.authorizationRequestResolver(authorizationRequestResolver))
                // Keep the REST API stateless-token friendly: unauthenticated /api/** calls
                // return 401 rather than being redirected into the interactive login flow.
                .exceptionHandling(ex -> ex.authenticationEntryPoint(
                        new HttpStatusServerEntryPoint(HttpStatus.UNAUTHORIZED)))
                .addFilterAfter(authFilter, SecurityWebFiltersOrder.AUTHENTICATION)
                .build();
    }
}
