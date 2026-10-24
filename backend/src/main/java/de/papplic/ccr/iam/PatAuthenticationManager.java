package de.papplic.ccr.iam;

import lombok.RequiredArgsConstructor;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.ReactiveAuthenticationManager;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Scheduler;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

@Component
@RequiredArgsConstructor
public class PatAuthenticationManager implements ReactiveAuthenticationManager {

    private static final Duration LAST_USED_RESOLUTION = Duration.ofMinutes(1);

    private final PersonalAccessTokenRepository tokenRepo;
    private final AppUserRepository userRepo;
    private final RoleBindingRepository roleRepo;
    private final TenantContext tenantContext;
    private final TransactionTemplate transactionTemplate;
    private final Scheduler virtualScheduler;

    @Override
    public Mono<Authentication> authenticate(Authentication authentication) {
        String rawToken = (String) authentication.getCredentials();
        return Mono.fromCallable(() -> transactionTemplate.execute(status -> {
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

            List<RoleBinding> roles = roleRepo.findByUserId(user.getId());

            // Refresh last_used_at at most once a minute: a write on every request adds load
            // without giving more useful information.
            Instant now = Instant.now();
            if (pat.getLastUsedAt() == null || pat.getLastUsedAt().isBefore(now.minus(LAST_USED_RESOLUTION))) {
                pat.setLastUsedAt(now);
                tokenRepo.save(pat);
            }

            List<SimpleGrantedAuthority> authorities = roles.stream()
                    .map(rb -> new SimpleGrantedAuthority("ROLE_" + rb.getRole().name()))
                    .toList();

            // Build project-role map for project-specific EDITOR checks in RBACAuthorizer.
            // Reuses the already-loaded role list — no extra DB query.
            // The unique constraint on role_binding rules out duplicates today. If one ever appears,
            // keep the stronger role (Role is declared ADMIN, EDITOR, VIEWER, so the lower ordinal wins)
            // instead of failing the login with IllegalStateException.
            Map<UUID, Role> projectRoles = roles.stream()
                    .filter(rb -> rb.getScopeType() == ScopeType.PROJECT)
                    .collect(Collectors.toMap(RoleBinding::getScopeId, RoleBinding::getRole,
                            (first, second) -> first.ordinal() <= second.ordinal() ? first : second));

            TprPrincipal principal = new TprPrincipal(
                    user.getId(), user.getTenantId(), user.getUsername(), authorities, projectRoles);

            return (Authentication) new TprAuthentication(principal, authorities);
        })).subscribeOn(virtualScheduler);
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
