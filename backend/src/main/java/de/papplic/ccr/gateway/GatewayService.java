package de.papplic.ccr.gateway;

import de.papplic.ccr.models.DataClassification;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

@Service
@RequiredArgsConstructor
public class GatewayService {

    private final AliasRegistryService aliasRegistryService;
    private final ProviderClient providerClient;
    private final LedgerWriter ledgerWriter;
    private final BudgetGuard budgetGuard;

    public OpenAiChatResponse chatCompletions(
            GatewayCallContext context,
            OpenAiChatRequest request) {
        long started = System.nanoTime();
        AliasResolution resolved = resolve(context, request);
        budgetGuard.check(context.tenantId(), context.projectId());
        try {
            OpenAiChatResponse response = providerClient.chatCompletions(
                    resolved.model(), request, resolved.timeoutMs());
            int durationMs = elapsedMs(started);
            Integer promptTokens = response.usage() == null ? null : response.usage().promptTokens();
            Integer completionTokens = response.usage() == null ? null : response.usage().completionTokens();
            BigDecimal cost = TokenCostEstimator.estimate(promptTokens, completionTokens);
            ledgerWriter.writeAsync(buildRecord(
                    context, resolved, false, promptTokens, completionTokens, cost, durationMs, "OK"));
            budgetGuard.recordSpend(context.tenantId(), context.projectId(), cost);
            return response;
        } catch (RuntimeException e) {
            int durationMs = elapsedMs(started);
            ledgerWriter.writeAsync(buildRecord(
                    context, resolved, false, null, null, BigDecimal.ZERO.setScale(4), durationMs, "PROVIDER_ERROR"));
            throw e;
        }
    }

    public Flux<String> streamChatCompletions(
            GatewayCallContext context,
            OpenAiChatRequest request) {
        long started = System.nanoTime();
        AliasResolution resolved = resolve(context, request);
        budgetGuard.check(context.tenantId(), context.projectId());
        AtomicLong firstByteNanos = new AtomicLong(0);
        return providerClient.streamChatCompletions(resolved.model(), request, resolved.timeoutMs())
                .doOnNext(chunk -> firstByteNanos.compareAndSet(0, System.nanoTime()))
                .doOnComplete(() -> ledgerWriter.writeAsync(buildRecord(
                        context,
                        resolved,
                        false,
                        null,
                        null,
                        BigDecimal.ZERO.setScale(4),
                        elapsedMs(started),
                        "OK")))
                .doOnError(err -> ledgerWriter.writeAsync(buildRecord(
                        context,
                        resolved,
                        false,
                        null,
                        null,
                        BigDecimal.ZERO.setScale(4),
                        elapsedMs(started),
                        "PROVIDER_ERROR")));
    }

    private AliasResolution resolve(GatewayCallContext context, OpenAiChatRequest request) {
        UUID tenantId = context.tenantId();
        DataClassification dataClass = context.dataClassification();
        String alias = context.alias();
        String effectiveAlias = (alias != null && !alias.isBlank())
                ? alias
                : (request != null ? request.model() : null);
        return aliasRegistryService.resolve(tenantId, effectiveAlias, dataClass);
    }

    private static GatewayLedgerRecord buildRecord(
            GatewayCallContext context,
            AliasResolution resolved,
            boolean fallbackUsed,
            Integer promptTokens,
            Integer completionTokens,
            BigDecimal costEur,
            int durationMs,
            String status) {
        UUID runId = UUID.randomUUID();
        return new GatewayLedgerRecord(
                runId,
                context.tenantId(),
                runId.toString(),
                context.sourceSystem(),
                resolved.alias(),
                resolved.model().modelId(),
                resolved.dataClassification().name(),
                context.traceId(),
                context.specRef(),
                context.taskRef(),
                context.promptSha256(),
                fallbackUsed,
                promptTokens,
                completionTokens,
                costEur,
                durationMs,
                status,
                Instant.now());
    }

    private static int elapsedMs(long startedNanos) {
        long ms = (System.nanoTime() - startedNanos) / 1_000_000L;
        return (int) Math.min(Math.max(ms, 0L), Integer.MAX_VALUE);
    }
}
