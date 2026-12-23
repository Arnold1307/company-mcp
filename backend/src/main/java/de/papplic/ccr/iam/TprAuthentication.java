package de.papplic.ccr.iam;

import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import java.util.Collection;

public class TprAuthentication extends AbstractAuthenticationToken {

    public static final String PAT = "PAT";
    public static final String OIDC = "OIDC";

    private final TprPrincipal principal;
    private final String authType;

    public TprAuthentication(TprPrincipal principal, Collection<? extends GrantedAuthority> authorities) {
        this(principal, authorities, PAT);
    }

    public TprAuthentication(TprPrincipal principal, Collection<? extends GrantedAuthority> authorities,
                             String authType) {
        super(authorities);
        this.principal = principal;
        this.authType = authType;
        setAuthenticated(true);
    }

    /** How the user signed in: {@link #PAT} or {@link #OIDC}. */
    public String getAuthType() {
        return authType;
    }

    @Override
    public Object getCredentials() {
        return null;
    }

    @Override
    public TprPrincipal getPrincipal() {
        return principal;
    }
}
