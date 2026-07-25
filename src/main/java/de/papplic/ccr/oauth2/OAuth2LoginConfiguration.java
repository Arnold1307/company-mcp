package de.papplic.ccr.oauth2;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.oauth2.client.registration.ReactiveClientRegistrationRepository;
import org.springframework.security.oauth2.client.web.server.DefaultServerOAuth2AuthorizationRequestResolver;
import org.springframework.security.oauth2.client.web.server.ServerOAuth2AuthorizationRequestResolver;

/**
 * OAuth2 / OIDC login configuration for Azure Entra ID (authorization code flow).
 *
 * <p>The {@link ReactiveClientRegistrationRepository} itself is built by Spring Boot's
 * auto-configuration from the {@code spring.security.oauth2.client.*} properties in
 * {@code application.yml} (the {@code entra-id} registration). Those properties use
 * explicit authorization/token/jwk endpoints rather than an {@code issuer-uri}, so no
 * OIDC discovery network call is performed at startup — the context boots offline.
 *
 * <p>This class exposes the {@link ServerOAuth2AuthorizationRequestResolver} that the
 * security filter chain wires into {@code oauth2Login()} to build the redirect to
 * Entra ID's authorization endpoint ({@code /oauth2/authorization/entra-id}).
 */
@Configuration
public class OAuth2LoginConfiguration {

    /** Registration id for the Entra ID client, matching {@code application.yml}. */
    public static final String REGISTRATION_ID = "entra-id";

    /** Base path Spring Security uses to initiate the authorization code flow. */
    public static final String AUTHORIZATION_REQUEST_BASE_URI = "/oauth2/authorization";

    /** Callback path Entra ID redirects back to after user consent. */
    public static final String CALLBACK_URI = "/login/oauth2/code/entra-id";

    @Bean
    public ServerOAuth2AuthorizationRequestResolver authorizationRequestResolver(
            ReactiveClientRegistrationRepository clientRegistrationRepository) {
        // Default base URI is /oauth2/authorization/{registrationId}, matching
        // AUTHORIZATION_REQUEST_BASE_URI above.
        return new DefaultServerOAuth2AuthorizationRequestResolver(clientRegistrationRepository);
    }
}
