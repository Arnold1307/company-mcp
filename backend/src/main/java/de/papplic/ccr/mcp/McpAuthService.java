package de.papplic.ccr.mcp;

import de.papplic.ccr.iam.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.Instant;

@Service
@RequiredArgsConstructor
public class McpAuthService {

    private static final Duration LAST_USED_RESOLUTION = Duration.ofMinutes(1);

    private final PersonalAccessTokenRepository tokenRepo;
    private final AppUserRepository userRepo;
    private final TenantContext tenantContext;
    private final TransactionTemplate transactionTemplate;

    public TprPrincipal authenticate(String authorizationHeader) {
        if (authorizationHeader == null || !authorizationHeader.startsWith("Bearer ccr_")) {
            throw new SecurityException("Missing or invalid authorization");
        }
        String rawToken = authorizationHeader.substring("Bearer ".length());
        String hash = PatAuthenticationManager.sha256Hex(rawToken);

        return transactionTemplate.execute(status -> {
            PersonalAccessToken pat = tokenRepo.findByTokenHash(hash)
                    .orElseThrow(() -> new SecurityException("Invalid token"));
            if (pat.getExpiresAt() != null && pat.getExpiresAt().isBefore(Instant.now())) {
                throw new SecurityException("Token expired");
            }
            // app_user is FORCE RLS — the tenant context must be activated before this query,
            // now that we know which tenant the token belongs to.
            tenantContext.activate(pat.getTenantId());
            AppUser user = userRepo.findById(pat.getUserId())
                    .orElseThrow(() -> new SecurityException("User not found"));

            // Refresh last_used_at at most once a minute to avoid DB write amplification
            // on every MCP tool/resource/prompt request.
            Instant now = Instant.now();
            if (pat.getLastUsedAt() == null || pat.getLastUsedAt().isBefore(now.minus(LAST_USED_RESOLUTION))) {
                pat.setLastUsedAt(now);
                tokenRepo.save(pat);
            }

            // MCP surface exposes read-only meta-tools; no write RBAC is enforced here,
            // so the principal carries no granted authorities.
            return new TprPrincipal(user.getId(), user.getTenantId(), user.getUsername(), java.util.List.of(), java.util.Map.of());
        });
    }
}
