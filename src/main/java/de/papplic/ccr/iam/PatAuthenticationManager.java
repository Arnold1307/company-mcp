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
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;

@Component
@RequiredArgsConstructor
public class PatAuthenticationManager implements ReactiveAuthenticationManager {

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

            // Update last_used_at
            pat.setLastUsedAt(Instant.now());
            tokenRepo.save(pat);

            List<SimpleGrantedAuthority> authorities = roles.stream()
                    .map(rb -> new SimpleGrantedAuthority("ROLE_" + rb.getRole().name()))
                    .toList();

            TprPrincipal principal = new TprPrincipal(
                    user.getId(), user.getTenantId(), user.getUsername(), authorities);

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
