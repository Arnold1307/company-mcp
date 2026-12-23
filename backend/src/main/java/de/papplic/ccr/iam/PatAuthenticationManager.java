package de.papplic.ccr.iam;

import lombok.RequiredArgsConstructor;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;

@Component
@RequiredArgsConstructor
public class PatAuthenticationManager implements AuthenticationManager {

    private static final Duration LAST_USED_RESOLUTION = Duration.ofMinutes(1);

    private final PersonalAccessTokenRepository tokenRepo;
    private final AppUserRepository userRepo;
    private final PrincipalLoader principalLoader;
    private final TenantContext tenantContext;
    private final TransactionTemplate transactionTemplate;

    @Override
    public Authentication authenticate(Authentication authentication) {
        String rawToken = (String) authentication.getCredentials();
        return transactionTemplate.execute(status -> {
            String hash = sha256Hex(rawToken);

            // PAT table: no FORCE RLS — owner bypasses, so this query works without tenant context
            PersonalAccessToken pat = tokenRepo.findByTokenHash(hash)
                    .orElseThrow(() -> new BadCredentialsException("Invalid token"));

            if (pat.getExpiresAt() != null && pat.getExpiresAt().isBefore(Instant.now())) {
                throw new BadCredentialsException("Token expired");
            }

            // Now we know the tenant — activate RLS context for subsequent queries
            tenantContext.activate(pat.getTenantId());

            AppUser user = userRepo.findById(pat.getUserId())
                    .orElseThrow(() -> new BadCredentialsException("User not found"));

            if (!user.isActive()) {
                throw new BadCredentialsException("User is deactivated");
            }

            // Refresh last_used_at at most once a minute: a write on every request adds load
            // without giving more useful information.
            Instant now = Instant.now();
            if (pat.getLastUsedAt() == null || pat.getLastUsedAt().isBefore(now.minus(LAST_USED_RESOLUTION))) {
                pat.setLastUsedAt(now);
                tokenRepo.save(pat);
            }

            TprPrincipal principal = principalLoader.load(user);
            return new TprAuthentication(principal, principal.authorities());
        });
    }

    public static String sha256Hex(String input) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(input.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new RuntimeException(e);
        }
    }
}
