package de.papplic.ccr.oauth2;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.web.DefaultOAuth2AuthorizationRequestResolver;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizationRequestRedirectFilter;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizationRequestResolver;

/**
 * OAuth2 / OIDC login configuration for Azure Entra ID (authorization code flow).
 */
@Configuration
public class OAuth2LoginConfiguration {

    /** Registration id for the Entra ID client, matching {@code application.yml}. */
    public static final String REGISTRATION_ID = "entra-id";

    /** Base path Spring Security uses to initiate the authorization code flow. */
    public static final String AUTHORIZATION_REQUEST_BASE_URI =
            OAuth2AuthorizationRequestRedirectFilter.DEFAULT_AUTHORIZATION_REQUEST_BASE_URI;

    /** Callback path Entra ID redirects back to after user consent. */
    public static final String CALLBACK_URI = "/login/oauth2/code/entra-id";

    @Bean
    public OAuth2AuthorizationRequestResolver authorizationRequestResolver(
            ClientRegistrationRepository clientRegistrationRepository) {
        return new DefaultOAuth2AuthorizationRequestResolver(
                clientRegistrationRepository, AUTHORIZATION_REQUEST_BASE_URI);
    }
}
