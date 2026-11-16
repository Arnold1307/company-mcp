package de.papplic.ccr.gateway;

import de.papplic.ccr.models.ApprovedModel;
import de.papplic.ccr.models.DataClassification;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/**
 * Resolves alias, checks budget, calls provider, writes ledger (WS-03 T2–T8).
 * Alias {@code test} is served from classpath files without a provider call.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class GatewayService {

    public interface PreparedStream {
        void stream(StreamListener listener);
    }

    public interface StreamListener {
        void onEvent(String payload);

        default boolean isCancelled() {
            return false;
        }

        default void onComplete() {
        }

        default void onError(Throwable error) {
        }
    }

    public static final class StreamCancelledException extends RuntimeException {
        public StreamCancelledException() {
            super("Stream cancelled by client");
        }
    }

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final AliasRegistryService aliasRegistryService;
    private final ProviderClient providerClient;
    private final LedgerWriter ledgerWriter;
    private final BudgetGuard budgetGuard;
    private final TestResponseCatalog testResponseCatalog;

    public OpenAiChatResponse chatCompletions(
            GatewayCallContext context,
            OpenAiChatRequest request) {
        long started = System.nanoTime();
        AliasResolution resolved = resolve(context, effectiveAlias(context, request == null ? null : request.model()));
        budgetGuard.check(context.tenantId(), context.projectId());

        if (TestResponseCatalog.isTestAlias(resolved.alias())) {
            OpenAiChatResponse canned = testResponseCatalog.chatCompletions();
            Integer promptTokens = canned.usage() == null ? null : canned.usage().promptTokens();
            Integer completionTokens = canned.usage() == null ? null : canned.usage().completionTokens();
            BigDecimal cost = TokenCostEstimator.estimate(promptTokens, completionTokens);
            ledgerWriter.writeAsync(buildRecord(
                    context, resolved, resolved.model(), false,
                    promptTokens, completionTokens, cost, elapsedMs(started), "OK"));
            budgetGuard.recordSpend(context.tenantId(), context.projectId(), cost);
            return canned;
        }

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

    public PreparedStream prepareStream(
            GatewayCallContext context,
            OpenAiChatRequest request) {
        AliasResolution resolved = resolve(context, effectiveAlias(context, request == null ? null : request.model()));
        budgetGuard.check(context.tenantId(), context.projectId());
        // Every execution represents its own upstream call and owns its accounting state.
        return listener -> {
            long started = System.nanoTime();
            ApprovedModel usedModel = resolved.model();
            boolean fallbackUsed = false;
            AtomicBoolean emitted = new AtomicBoolean();
            AtomicBoolean done = new AtomicBoolean();
            AtomicReference<Integer> promptTokens = new AtomicReference<>();
            AtomicReference<Integer> completionTokens = new AtomicReference<>();
            String status = "PROVIDER_ERROR";
            Throwable terminalError = null;
            boolean completedNormally = false;

            Consumer<String> onPayload = payload -> {
                if (listener.isCancelled()) {
                    throw new StreamCancelledException();
                }
                emitted.set(true);
                if ("[DONE]".equals(payload)) {
                    done.set(true);
                } else {
                    captureUsage(payload, promptTokens, completionTokens);
                }
                listener.onEvent(payload);
            };

            try {
                if (TestResponseCatalog.isTestAlias(resolved.alias())) {
                    for (String payload : testStreamPayloads()) {
                        onPayload.accept(payload);
                    }
                } else {
                    try {
                        providerClient.streamChatCompletions(
                                resolved.model(), request, resolved.timeoutMs(), onPayload, listener::isCancelled);
                    } catch (ProviderErrorException error) {
                        // Replaying after a visible delta would concatenate two different answers.
                        if (resolved.fallback() == null || emitted.get() || listener.isCancelled()) {
                            throw error;
                        }
                        usedModel = resolved.fallback();
                        fallbackUsed = true;
                        providerClient.streamChatCompletions(
                                usedModel, request, resolved.timeoutMs(), onPayload, listener::isCancelled);
                    }
                }
                if (done.get() || !listener.isCancelled()) {
                    status = "OK";
                    completedNormally = true;
                } else {
                    status = "CANCELLED";
                }
            } catch (StreamCancelledException cancelled) {
                status = done.get() ? "OK" : "CANCELLED";
            } catch (Throwable error) {
                if (done.get()) {
                    status = "OK";
                } else if (listener.isCancelled()) {
                    status = "CANCELLED";
                } else {
                    status = "PROVIDER_ERROR";
                    terminalError = error;
                }
            } finally {
                BigDecimal cost = TokenCostEstimator.estimate(promptTokens.get(), completionTokens.get());
                GatewayLedgerRecord record = buildRecord(context, resolved, usedModel, fallbackUsed,
                        promptTokens.get(), completionTokens.get(), cost, elapsedMs(started), status);
                Thread.startVirtualThread(() -> {
                    ledgerWriter.writeAsync(record);
                    try {
                        budgetGuard.recordSpend(context.tenantId(), context.projectId(), cost);
                    } catch (RuntimeException error) {
                        log.warn("Failed to record streaming budget spend for run {}", record.runId(), error);
                    }
                });
            }

            if (completedNormally) {
                listener.onComplete();
            } else if (terminalError != null) {
                listener.onError(terminalError);
            }
        };
    }

    private List<String> testStreamPayloads() {
        OpenAiChatResponse canned = testResponseCatalog.chatCompletions();
        String text = canned.choices().getFirst().message().content();
        return List.of(
                JSON.writeValueAsString(Map.of("id", canned.id(), "object", "chat.completion.chunk", "model", canned.model(),
                        "choices", List.of(Map.of("index", 0, "delta", Map.of("role", "assistant", "content", text),
                                "finish_reason", "stop")))),
                JSON.writeValueAsString(Map.of("id", canned.id(), "object", "chat.completion.chunk", "model", canned.model(),
                        "choices", List.of(), "usage", canned.usage())),
                "[DONE]");
    }

    private static void captureUsage(String payload, AtomicReference<Integer> prompt, AtomicReference<Integer> completion) {
        try {
            JsonNode usage = JSON.readTree(payload).path("usage");
            captureTokenCount(usage.path("prompt_tokens"), prompt);
            captureTokenCount(usage.path("completion_tokens"), completion);
        } catch (RuntimeException ignored) {
            // Passthrough data may be provider-specific. Never store or log its plaintext.
        }
    }

    private static void captureTokenCount(JsonNode node, AtomicReference<Integer> target) {
        if (node.isIntegralNumber() && node.canConvertToInt() && node.intValue() >= 0) {
            target.set(node.intValue());
        }
    }

    public OpenAiEmbeddingResponse embeddings(GatewayCallContext context, OpenAiEmbeddingRequest request) {
        long started = System.nanoTime();
        AliasResolution resolved = resolve(context, effectiveAlias(context, request == null ? null : request.model()));
        budgetGuard.check(context.tenantId(), context.projectId());

        if (TestResponseCatalog.isTestAlias(resolved.alias())) {
            OpenAiEmbeddingResponse canned = testResponseCatalog.embeddings();
            Integer promptTokens = canned.usage() == null ? null : canned.usage().promptTokens();
            BigDecimal cost = TokenCostEstimator.estimate(promptTokens, 0);
            ledgerWriter.writeAsync(buildRecord(
                    context, resolved, resolved.model(), false,
                    promptTokens, 0, cost, elapsedMs(started), "OK"));
            budgetGuard.recordSpend(context.tenantId(), context.projectId(), cost);
            return canned;
        }

        ApprovedModel usedModel = resolved.model();
        boolean fallbackUsed = false;
        try {
            OpenAiEmbeddingResponse response;
            try {
                response = providerClient.embeddings(resolved.model(), request, resolved.timeoutMs());
            } catch (ProviderErrorException primaryError) {
                if (resolved.fallback() == null) {
                    throw primaryError;
                }
                usedModel = resolved.fallback();
                fallbackUsed = true;
                response = providerClient.embeddings(usedModel, request, resolved.timeoutMs());
            }
            Integer promptTokens = response.usage() == null ? null : response.usage().promptTokens();
            BigDecimal cost = TokenCostEstimator.estimate(promptTokens, 0);
            ledgerWriter.writeAsync(buildRecord(
                    context, resolved, usedModel, fallbackUsed,
                    promptTokens, 0, cost, elapsedMs(started), "OK"));
            budgetGuard.recordSpend(context.tenantId(), context.projectId(), cost);
            return response;
        } catch (RuntimeException e) {
            ledgerWriter.writeAsync(buildRecord(
                    context, resolved, usedModel, fallbackUsed,
                    null, null, BigDecimal.ZERO.setScale(4), elapsedMs(started), "PROVIDER_ERROR"));
            throw e;
        }
    }

    public Map<String, Object> messages(GatewayCallContext context, AnthropicMessagesRequest request) {
        if (TestResponseCatalog.isTestAlias(effectiveAlias(context, request == null ? null : request.model()))) {
            AliasResolution resolved = resolve(context, TestResponseCatalog.ALIAS);
            budgetGuard.check(context.tenantId(), context.projectId());
            Map<String, Object> canned = testResponseCatalog.messages();
            ledgerWriter.writeAsync(buildRecord(
                    context, resolved, resolved.model(), false,
                    1, 1, TokenCostEstimator.estimate(1, 1), 0, "OK"));
            return canned;
        }

        OpenAiChatRequest openAi = toOpenAiChatRequest(request);
        OpenAiChatResponse chat = chatCompletions(
                new GatewayCallContext(
                        context.tenantId(),
                        context.projectId(),
                        context.sourceSystem(),
                        openAi.model(),
                        context.dataClassification(),
                        context.traceId(),
                        context.specRef(),
                        context.taskRef(),
                        context.promptSha256()),
                openAi);
        return toAnthropicMessage(chat);
    }

    public Map<String, Object> listModels(UUID tenantId) {
        List<String> aliases = aliasRegistryService.listAliasNames(tenantId);
        List<Map<String, Object>> data = new ArrayList<>();
        for (String alias : aliases) {
            if (TestResponseCatalog.isTestAlias(alias) && !testResponseCatalog.isEnabled()) {
                continue;
            }
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", alias);
            item.put("object", "model");
            item.put("owned_by", "company-mcp");
            data.add(item);
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("object", "list");
        body.put("data", data);
        return body;
    }

    private AliasResolution resolve(GatewayCallContext context, String alias) {
        if (TestResponseCatalog.isTestAlias(alias)) {
            testResponseCatalog.requireEnabled();
        }
        return aliasRegistryService.resolve(context.tenantId(), alias, context.dataClassification());
    }

    private static String effectiveAlias(GatewayCallContext context, String requestModel) {
        if (context.alias() != null && !context.alias().isBlank()) {
            return context.alias();
        }
        return requestModel;
    }

    private static OpenAiChatRequest toOpenAiChatRequest(AnthropicMessagesRequest request) {
        if (request == null || request.messages() == null || request.messages().isEmpty()) {
            throw new IllegalArgumentException("messages must not be empty");
        }
        List<OpenAiChatMessage> messages = new ArrayList<>();
        if (request.system() != null && !request.system().isBlank()) {
            messages.add(new OpenAiChatMessage("system", request.system(), null, null, null));
        }
        for (AnthropicMessagesRequest.Message message : request.messages()) {
            messages.add(new OpenAiChatMessage(
                    message.role(),
                    AnthropicMessagesRequest.contentAsText(message.content()),
                    null,
                    null,
                    null));
        }
        return new OpenAiChatRequest(
                request.model(),
                messages,
                request.temperature(),
                request.maxTokens(),
                false,
                null,
                null);
    }

    private static Map<String, Object> toAnthropicMessage(OpenAiChatResponse chat) {
        String text = "";
        if (chat.choices() != null && !chat.choices().isEmpty()
                && chat.choices().getFirst().message() != null
                && chat.choices().getFirst().message().content() != null) {
            text = chat.choices().getFirst().message().content();
        }
        int inputTokens = chat.usage() == null ? 0 : chat.usage().promptTokens();
        int outputTokens = chat.usage() == null ? 0 : chat.usage().completionTokens();
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("id", chat.id() == null ? "msg_" + UUID.randomUUID() : chat.id());
        body.put("type", "message");
        body.put("role", "assistant");
        body.put("content", List.of(Map.of("type", "text", "text", text)));
        body.put("model", chat.model());
        body.put("stop_reason", "end_turn");
        body.put("usage", Map.of("input_tokens", inputTokens, "output_tokens", outputTokens));
        return body;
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
