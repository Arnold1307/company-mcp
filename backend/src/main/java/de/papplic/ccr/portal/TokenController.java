package de.papplic.ccr.portal;

import de.papplic.ccr.iam.*;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Scheduler;

import java.security.SecureRandom;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/tokens")
@RequiredArgsConstructor
public class TokenController {

    private final PersonalAccessTokenRepository tokenRepo;
    private final TenantContext tenantContext;
    private final TransactionTemplate transactionTemplate;
    private final Scheduler virtualScheduler;

    @GetMapping
    public Mono<List<Map<String, Object>>> list(@AuthenticationPrincipal TprPrincipal p) {
        return Mono.fromCallable(() -> transactionTemplate.execute(status -> {
            tenantContext.activate(p.tenantId());
            return tokenRepo.findByUserId(p.userId()).stream()
                    .map(t -> Map.<String, Object>of(
                            "id", t.getId().toString(),
                            "name", t.getName(),
                            "prefix", t.getTokenPrefix(),
                            "expiresAt", t.getExpiresAt() != null ? t.getExpiresAt().toString() : "",
                            "lastUsedAt", t.getLastUsedAt() != null ? t.getLastUsedAt().toString() : ""))
                    .toList();
        })).subscribeOn(virtualScheduler);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public Mono<Map<String, Object>> create(@RequestBody Map<String, String> body,
                                             @AuthenticationPrincipal TprPrincipal p) {
        return Mono.fromCallable(() -> transactionTemplate.execute(status -> {
            tenantContext.activate(p.tenantId());

            byte[] randomBytes = new byte[20];
            new SecureRandom().nextBytes(randomBytes);
            String rawToken = "ccr_" + HexFormat.of().formatHex(randomBytes);
            String hash = PatAuthenticationManager.sha256Hex(rawToken);

            PersonalAccessToken pat = new PersonalAccessToken();
            pat.setTenantId(p.tenantId());
            pat.setUserId(p.userId());
            pat.setName(body.get("name"));
            pat.setTokenHash(hash);
            pat.setTokenPrefix(rawToken.substring(0, 8));
            if (body.containsKey("expiresAt") && body.get("expiresAt") != null) {
                pat.setExpiresAt(Instant.parse(body.get("expiresAt")));
            }
            tokenRepo.save(pat);

            return Map.<String, Object>of(
                    "id", pat.getId().toString(),
                    "name", pat.getName(),
                    "token", rawToken,
                    "prefix", pat.getTokenPrefix());
        })).subscribeOn(virtualScheduler);
    }

    @DeleteMapping("/{tokenId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public Mono<Void> revoke(@PathVariable UUID tokenId,
                              @AuthenticationPrincipal TprPrincipal p) {
        return Mono.fromRunnable(() -> transactionTemplate.execute(status -> {
            tenantContext.activate(p.tenantId());
            tokenRepo.deleteById(tokenId);
            return null;
        })).subscribeOn(virtualScheduler).then();
    }
}
