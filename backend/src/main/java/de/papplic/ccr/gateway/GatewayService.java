package de.papplic.ccr.gateway;

import de.papplic.ccr.models.ApprovedModel;
import de.papplic.ccr.models.DataClassification;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Resolves alias, checks budget, calls provider, writes ledger (WS-03 T2–T7).
 * On provider failure retries once with the registry fallback when present.
 */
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

        ApprovedModel usedModel = resolved.model();
        boolean fallbackUsed = false;
        try {
            OpenAiChatResponse response;
            try {
                response = providerClient.chatCompletions(
                        resolved.model(), request, resolved.timeoutMs());
            } catch (ProviderErrorException primaryError) {
                if (resolved.fallback() == null) {
                    throw primaryError;
                }
                usedModel = resolved.fallback();
                fallbackUsed = true;
                response = providerClient.chatCompletions(
                        usedModel, request, resolved.timeoutMs());
            }

            int durationMs = elapsedMs(started);
            Integer promptTokens = response.usage() == null ? null : response.usage().promptTokens();
            Integer completionTokens = response.usage() == null ? null : response.usage().completionTokens();
            BigDecimal cost = TokenCostEstimator.estimate(promptTokens, completionTokens);
            ledgerWriter.writeAsync(buildRecord(
                    context, resolved, usedModel, fallbackUsed,
                    promptTokens, completionTokens, cost, durationMs, "OK"));
            budgetGuard.recordSpend(context.tenantId(), context.projectId(), cost);
            return response;
        } catch (RuntimeException e) {
            int durationMs = elapsedMs(started);
            ledgerWriter.writeAsync(buildRecord(
                    context, resolved, usedModel, fallbackUsed,
                    null, null, BigDecimal.ZERO.setScale(4), durationMs, "PROVIDER_ERROR"));
            throw e;
        }
    }

    public Flux<String> streamChatCompletions(
            GatewayCallContext context,
            OpenAiChatRequest request) {
        long started = System.nanoTime();
        AliasResolution resolved = resolve(context, request);
        budgetGuard.check(context.tenantId(), context.projectId());

        AtomicReference<ApprovedModel> usedModel = new AtomicReference<>(resolved.model());
        AtomicBoolean fallbackUsed = new AtomicBoolean(false);

        Flux<String> primary = providerClient.streamChatCompletions(
                resolved.model(), request, resolved.timeoutMs());

        Flux<String> withFallback = resolved.fallback() == null
                ? primary
                : primary.onErrorResume(ProviderErrorException.class, err -> {
                    usedModel.set(resolved.fallback());
                    fallbackUsed.set(true);
                    return providerClient.streamChatCompletions(
                            resolved.fallback(), request, resolved.timeoutMs());
                });

        return withFallback
                .doOnComplete(() -> ledgerWriter.writeAsync(buildRecord(
                        context,
                        resolved,
                        usedModel.get(),
                        fallbackUsed.get(),
                        null,
                        null,
                        BigDecimal.ZERO.setScale(4),
                        elapsedMs(started),
                        "OK")))
                .doOnError(err -> ledgerWriter.writeAsync(buildRecord(
                        context,
                        resolved,
                        usedModel.get(),
                        fallbackUsed.get(),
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
            ApprovedModel usedModel,
            boolean fallbackUsed,
            Integer promptTokens,
            Integer completionTokens,
            BigDecimal costEur,
            int durationMs,
            String status) {
        UUID runId = UUID.randomUUID();
        String modelId = usedModel != null ? usedModel.modelId() : resolved.model().modelId();
        return new GatewayLedgerRecord(
                runId,
                context.tenantId(),
                runId.toString(),
                context.sourceSystem(),
                resolved.alias(),
                modelId,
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
