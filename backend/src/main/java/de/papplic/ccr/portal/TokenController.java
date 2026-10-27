package de.papplic.ccr.portal;

import de.papplic.ccr.audit.AuditEventService;
import de.papplic.ccr.iam.PatAuthenticationManager;
import de.papplic.ccr.iam.PersonalAccessToken;
import de.papplic.ccr.iam.PersonalAccessTokenRepository;
import de.papplic.ccr.iam.TenantContext;
import de.papplic.ccr.iam.TprPrincipal;
import de.papplic.ccr.portal.dto.CreateTokenRequest;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Scheduler;

import java.security.SecureRandom;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.UUID;

@Tag(name = "Tokens")
@RestController
@RequestMapping("/api/v1/tokens")
@RequiredArgsConstructor
public class TokenController {

    private static final SecureRandom RANDOM = new SecureRandom();

    private final PersonalAccessTokenRepository tokenRepo;
    private final TenantContext tenantContext;
    private final TransactionTemplate transactionTemplate;
    private final Scheduler virtualScheduler;
    private final AuditEventService auditEventService;

    @Operation(summary = "List personal access tokens", responses = @ApiResponse(responseCode = "200"))
    @GetMapping
    public Mono<List<Map<String, Object>>> list(@AuthenticationPrincipal TprPrincipal p) {
        return Mono.fromCallable(() -> transactionTemplate.execute(status -> {
            tenantContext.activate(p.tenantId());
            return tokenRepo.findByUserId(p.userId()).stream()
                    .map(this::toSummary)
                    .toList();
        })).subscribeOn(virtualScheduler);
    }

    @Operation(summary = "Create a personal access token", responses = @ApiResponse(responseCode = "201"))
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public Mono<Map<String, Object>> create(@Valid @RequestBody CreateTokenRequest request,
                                             @AuthenticationPrincipal TprPrincipal p) {
        return Mono.fromCallable(() -> transactionTemplate.execute(status -> {
            tenantContext.activate(p.tenantId());

            byte[] randomBytes = new byte[20];
            RANDOM.nextBytes(randomBytes);
            String rawToken = "ccr_" + HexFormat.of().formatHex(randomBytes);

            PersonalAccessToken pat = new PersonalAccessToken();
            pat.setTenantId(p.tenantId());
            pat.setUserId(p.userId());
            pat.setName(request.getName().trim());
            pat.setTokenHash(PatAuthenticationManager.sha256Hex(rawToken));
            pat.setTokenPrefix(rawToken.substring(0, 8));
            pat.setExpiresAt(parseExpiresAt(request.getExpiresAt()));
            tokenRepo.save(pat);
            auditEventService.record(p.tenantId(), p.userId(), "TOKEN_CREATED", "TOKEN", pat.getId(),
                    Map.of("name", pat.getName(), "prefix", pat.getTokenPrefix()));

            // The raw token is returned exactly once; only its SHA-256 hash is stored.
            return Map.<String, Object>of(
                    "id", pat.getId().toString(),
                    "name", pat.getName(),
                    "token", rawToken,
                    "prefix", pat.getTokenPrefix());
        })).subscribeOn(virtualScheduler);
    }

    /**
     * Revokes one of the caller's own tokens. A token that belongs to someone else is reported
     * as 404, the same as a token that does not exist, so the endpoint does not reveal which ids exist.
     */
    @Operation(summary = "Revoke a personal access token", responses = @ApiResponse(responseCode = "204"))
    @DeleteMapping("/{tokenId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public Mono<Void> revoke(@PathVariable UUID tokenId,
                              @AuthenticationPrincipal TprPrincipal p) {
        return Mono.fromRunnable(() -> transactionTemplate.execute(status -> {
            tenantContext.activate(p.tenantId());
            long deleted = tokenRepo.deleteByIdAndUserId(tokenId, p.userId());
            if (deleted == 0) {
                throw new NoSuchElementException("Token not found");
            }
            auditEventService.record(p.tenantId(), p.userId(), "TOKEN_REVOKED", "TOKEN", tokenId, Map.of());
            return null;
        })).subscribeOn(virtualScheduler).then();
    }

    private Map<String, Object> toSummary(PersonalAccessToken t) {
        return Map.of(
                "id", t.getId().toString(),
                "name", t.getName(),
                "prefix", t.getTokenPrefix(),
                "expiresAt", t.getExpiresAt() != null ? t.getExpiresAt().toString() : "",
                "lastUsedAt", t.getLastUsedAt() != null ? t.getLastUsedAt().toString() : "");
    }

    private static Instant parseExpiresAt(String expiresAt) {
        if (expiresAt == null || expiresAt.isBlank()) {
            return null;
        }
        try {
            return Instant.parse(expiresAt.trim());
        } catch (DateTimeParseException e) {
            throw new IllegalArgumentException(
                    "expiresAt must be an ISO-8601 instant, e.g. 2099-01-01T00:00:00Z");
        }
    }
}
