package de.papplic.ccr.config;

import de.papplic.ccr.iam.PatAuthenticationFilter;
import de.papplic.ccr.iam.PatAuthenticationManager;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizationRequestResolver;
import org.springframework.security.oauth2.client.web.OAuth2LoginAuthenticationFilter;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;

@Configuration
@EnableWebSecurity
public class SecurityConfig {

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http,
                                            PatAuthenticationManager authManager,
                                            OAuth2AuthorizationRequestResolver authorizationRequestResolver) throws Exception {
        AuthenticationEntryPoint entryPoint = new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED);
        PatAuthenticationFilter patFilter = new PatAuthenticationFilter(authManager, entryPoint);

        return http
                .csrf(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .authorizeHttpRequests(exchanges -> exchanges
                        .requestMatchers("/mcp/**").permitAll()
                        // OAuth2 authorization-code endpoints must be reachable
                        // unauthenticated so the browser can start/finish the flow.
                        .requestMatchers("/oauth2/**", "/login/**").permitAll()
                        // Swagger UI and API docs are public
                        .requestMatchers("/swagger-ui.html", "/swagger-ui/**",
                                "/api-docs", "/api-docs/**", "/webjars/**").permitAll()
                        // Inbound webhook sync from KANON
                        .requestMatchers("/api/v1/catalog/sync", "/api/v1/items/sync-from-kanon").permitAll()
                        // Comparisons endpoint is guarded by ServiceTokenGuard (X-Company-Mcp-Token)
                        .requestMatchers("/api/v1/models/comparisons").permitAll()
                        // Cost reporting is written by the agent runtime and guarded by ServiceTokenGuard
                        .requestMatchers(HttpMethod.POST, "/api/v1/analytics/kosten").permitAll()
                        // sdlc-event/v1 intake from service senders, guarded by ServiceTokenGuard (WS-06 T2)
                        .requestMatchers(HttpMethod.POST, "/api/v1/events").permitAll()
                        // Alertmanager-Webhook (WS-23 T4, A-4): kein PAT, ServiceTokenGuard regelt den Zugriff
                        .requestMatchers(HttpMethod.POST, "/api/v1/incidents/webhook").permitAll()
                        // Rule proposals intake supports ServiceTokenGuard (X-Company-Mcp-Token) OR authenticated RBAC user
                        .requestMatchers(HttpMethod.POST, "/api/v1/rule-proposals").permitAll()
                        .requestMatchers("/api/**").authenticated()
                        .anyRequest().permitAll())
                .oauth2Login(oauth2 -> oauth2
                        .authorizationEndpoint(ae -> ae.authorizationRequestResolver(authorizationRequestResolver)))
                // Keep the REST API stateless-token friendly: unauthenticated /api/** calls
                // return 401 rather than being redirected into the interactive login flow.
                .exceptionHandling(ex -> ex.authenticationEntryPoint(entryPoint))
                .addFilterAfter(patFilter, OAuth2LoginAuthenticationFilter.class)
                .build();
    }
}
