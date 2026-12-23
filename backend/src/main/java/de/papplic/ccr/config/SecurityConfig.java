package de.papplic.ccr.config;

import de.papplic.ccr.iam.PatAuthenticationFilter;
import de.papplic.ccr.iam.PatAuthenticationManager;
import de.papplic.ccr.iam.Role;
import de.papplic.ccr.iam.TprPrincipal;
import de.papplic.ccr.portal.ServiceTokenGuard;
import de.papplic.ccr.oauth2.OidcSessionFilter;
import de.papplic.ccr.oauth2.OidcSessionPrincipals;
import de.papplic.ccr.oauth2.ProvisioningOidcUserService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.web.authentication.logout.HttpStatusReturningLogoutSuccessHandler;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizationRequestResolver;
import org.springframework.security.oauth2.client.web.OAuth2LoginAuthenticationFilter;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfFilter;
import org.springframework.security.web.csrf.CsrfTokenRequestAttributeHandler;
import jakarta.servlet.http.HttpServletRequest;

import java.util.Set;

@Configuration
@EnableWebSecurity
public class SecurityConfig {

    private static final Set<String> SAFE_METHODS = Set.of("GET", "HEAD", "TRACE", "OPTIONS");

    /**
     * CSRF protection applies only to browser-session requests that change state.
     *
     * <ul>
     *   <li>Safe methods never need a token.</li>
     *   <li>A request with an {@code Authorization} header is a PAT or service client. Browsers do not
     *       attach that header on cross-site requests, so it cannot be forged by a third-party page.</li>
     *   <li>Without a session there is no ambient credential to forge (service-token senders, anonymous calls).</li>
     * </ul>
     */
    static boolean requiresCsrfProtection(HttpServletRequest request) {
        if (SAFE_METHODS.contains(request.getMethod())) {
            return false;
        }
        if (request.getHeader(HttpHeaders.AUTHORIZATION) != null) {
            return false;
        }
        return request.getSession(false) != null;
    }

    @Bean
    CookieCsrfTokenRepository csrfTokenRepository(
            @Value("${company-mcp.security.secure-cookies:true}") boolean secureCookies) {
        CookieCsrfTokenRepository repo = CookieCsrfTokenRepository.withHttpOnlyFalse();
        repo.setCookieCustomizer(cookie -> cookie.secure(secureCookies).sameSite("Lax").path("/"));
        return repo;
    }

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http,
                                            PatAuthenticationManager authManager,
                                            OAuth2AuthorizationRequestResolver authorizationRequestResolver,
                                            ServiceTokenGuard serviceTokenGuard,
                                            RBACAuthorizer rbacAuthorizer,
                                            ProvisioningOidcUserService oidcUserService,
                                            OidcSessionPrincipals oidcSessionPrincipals,
                                            CookieCsrfTokenRepository csrfTokenRepository) throws Exception {
        AuthenticationEntryPoint entryPoint = new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED);
        PatAuthenticationFilter patFilter = new PatAuthenticationFilter(authManager, entryPoint);

        return http
                .csrf(csrf -> csrf
                        .csrfTokenRepository(csrfTokenRepository)
                        .csrfTokenRequestHandler(new CsrfTokenRequestAttributeHandler())
                        .requireCsrfProtectionMatcher(SecurityConfig::requiresCsrfProtection))
                .addFilterAfter(new CsrfCookieFilter(), CsrfFilter.class)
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
                        // WS-24 feed validates a tenant-scoped service token and its event-read scopes.
                        .requestMatchers(HttpMethod.GET, "/api/v1/events").permitAll()
                        // Lesepfad für Golden-Path-Schritt 7 (WS-25): ServiceTokenGuard und Mandant im Controller
                        .requestMatchers(HttpMethod.GET, "/api/v1/events/*").permitAll()
                        // Alertmanager-Webhook (WS-23 T4, A-4): kein PAT, ServiceTokenGuard regelt den Zugriff
                        .requestMatchers(HttpMethod.POST, "/api/v1/incidents/webhook", "/api/v1/incidents/closed").permitAll()
                        // Rule proposals intake supports ServiceTokenGuard (X-Company-Mcp-Token) OR authenticated RBAC user
                        .requestMatchers(HttpMethod.POST, "/api/v1/rule-proposals").permitAll()
                        .requestMatchers("/api/**").authenticated()
                        // Default-deny: everything not listed above is refused for anonymous callers.
                        // Public on purpose: container health probe, /llm/** (each controller checks
                        // X-Company-Mcp-Token itself), and the error page.
                        // /actuator/prometheus requires either the global service token (X-Company-Mcp-Token)
                        // or an authenticated ADMIN / PLATFORM_ADMIN principal.
                        .requestMatchers("/actuator/health", "/actuator/health/**").permitAll()
                        .requestMatchers("/actuator/prometheus").access((authentication, context) -> {
                            if (serviceTokenGuard.matches(context.getRequest().getHeader(ServiceTokenGuard.HEADER))) {
                                return new AuthorizationDecision(true);
                            }
                            Authentication auth = authentication.get();
                            boolean isAdmin = auth != null
                                    && auth.isAuthenticated()
                                    && auth.getPrincipal() instanceof TprPrincipal principal
                                    && rbacAuthorizer.hasRole(principal, Role.ADMIN, Role.PLATFORM_ADMIN);
                            return new AuthorizationDecision(isAdmin);
                        })
                        .requestMatchers("/llm/**", "/error").permitAll()
                        .anyRequest().denyAll())
                .oauth2Login(oauth2 -> oauth2
                        .authorizationEndpoint(ae -> ae.authorizationRequestResolver(authorizationRequestResolver))
                        .userInfoEndpoint(userInfo -> userInfo.oidcUserService(oidcUserService)))
                .logout(logout -> logout
                        .logoutUrl("/api/v1/auth/logout")
                        .logoutSuccessHandler(new HttpStatusReturningLogoutSuccessHandler(HttpStatus.NO_CONTENT)))
                // Keep the REST API stateless-token friendly: unauthenticated /api/** calls
                // return 401 rather than being redirected into the interactive login flow.
                .exceptionHandling(ex -> ex.authenticationEntryPoint(entryPoint))
                .addFilterAfter(new OidcSessionFilter(oidcSessionPrincipals), OAuth2LoginAuthenticationFilter.class)
                .addFilterAfter(patFilter, OAuth2LoginAuthenticationFilter.class)
                .build();
    }
}
