package de.papplic.ccr.iam;

import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import java.util.Collection;

public class TprAuthentication extends AbstractAuthenticationToken {

    private final TprPrincipal principal;

    public TprAuthentication(TprPrincipal principal, Collection<? extends GrantedAuthority> authorities) {
        super(authorities);
        this.principal = principal;
        setAuthenticated(true);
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
