package de.papplic.ccr.oauth2;

import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.oauth2.client.oidc.userinfo.OidcUserRequest;
import org.springframework.security.oauth2.client.userinfo.OAuth2UserService;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.stereotype.Component;

/**
 * Creates or updates the internal user while the Entra login is still running, so that a login
 * without a usable account fails as a login (back to the login page) instead of later in the API.
 */
@Component
@RequiredArgsConstructor
public class ProvisioningOidcUserService implements OAuth2UserService<OidcUserRequest, OidcUser> {

    private final OAuth2UserService<OidcUserRequest, OidcUser> delegate =
            new org.springframework.security.oauth2.client.oidc.userinfo.OidcUserService();

    private final OidcSessionPrincipals principals;

    @Override
    public OidcUser loadUser(OidcUserRequest request) {
        OidcUser user = delegate.loadUser(request);
        try {
            principals.provision(user);
        } catch (IllegalArgumentException | DataIntegrityViolationException e) {
            // Missing or malformed tid/oid, or a directory that is not a tenant here.
            throw rejected(e);
        }
        if (principals.current(user).isEmpty()) {
            throw rejected(null);
        }
        return user;
    }

    private static OAuth2AuthenticationException rejected(Exception cause) {
        return new OAuth2AuthenticationException(new OAuth2Error("access_denied"),
                "No active account for this Entra identity", cause);
    }
}
