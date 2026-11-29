package de.papplic.ccr.gateway;

import de.papplic.ccr.models.ApprovedModel;
import de.papplic.ccr.models.DataClassification;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import java.math.BigDecimal;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class GatewayStreamingTest {
    private static final String USAGE = "{\"choices\":[],\"usage\":{\"prompt_tokens\":1000,\"completion_tokens\":3000,\"total_tokens\":4000}}";
    private static final String DELTA = "{\"choices\":[{\"delta\":{\"content\":\"hello\"}}]}";
    private static final ApprovedModel PRIMARY = model("primary");
    private static final ApprovedModel FALLBACK = model("fallback");
    private static final GatewayCallContext CONTEXT = new GatewayCallContext(
            UUID.randomUUID(), UUID.randomUUID(), "speclab", "standard", DataClassification.CONFIDENTIAL,
            "4bf92f3577b34da6a3ce929d0e0e4736", "SPEC-1", "TASK-1", "a".repeat(64));
    private static final OpenAiChatRequest REQUEST = new OpenAiChatRequest(
            "standard", List.of(new OpenAiChatMessage("user", "private input", null, null, null)),
            null, null, true, null, null);

    @Test
    void completeStreamRecordsReportedUsageAndBudgetSpendExactlyOnce() {
        Fixture fixture = new Fixture(false, events(DELTA, USAGE, "[DONE]"));
        List<String> collected = new ArrayList<>();
        AtomicBoolean completed = new AtomicBoolean();
        fixture.service.prepareStream(CONTEXT, REQUEST).stream(new GatewayService.StreamListener() {
            @Override public void onEvent(String payload) { collected.add(payload); }
            @Override public void onComplete() { completed.set(true); }
        });

        assertThat(completed.get()).isTrue();
        assertThat(collected).containsExactly(DELTA, USAGE, "[DONE]");
        fixture.assertRecorded("OK", "primary", false, 1000, 3000, "0.0500");
        assertThat(fixture.records.getFirst().traceId()).isEqualTo(CONTEXT.traceId());
        assertThat(fixture.records.getFirst().promptSha256()).isEqualTo("a".repeat(64));
    }

    @Test
    void cancellationRecordsOnePartialRunAndKnownUsageSpend() {
        Fixture fixture = new Fixture(false, eventsThenHang(USAGE));
        List<String> collected = new ArrayList<>();
        AtomicBoolean cancelled = new AtomicBoolean(false);
        fixture.service.prepareStream(CONTEXT, REQUEST).stream(new GatewayService.StreamListener() {
            @Override
            public void onEvent(String payload) {
                collected.add(payload);
                cancelled.set(true);
            }

            @Override
            public boolean isCancelled() {
                return cancelled.get();
            }
        });

        assertThat(collected).containsExactly(USAGE);
        fixture.assertRecorded("CANCELLED", "primary", false, 1000, 3000, "0.0500");
    }

    @Test
    void failureAfterPayloadNeverReplaysFallbackAndRecordsKnownUsage() {
        Fixture fixture = new Fixture(true,
                eventsThenError(new IllegalStateException("connection reset"), DELTA, USAGE),
                events("duplicate", "[DONE]"));
        List<String> collected = new ArrayList<>();
        AtomicReference<Throwable> terminalError = new AtomicReference<>();

        fixture.service.prepareStream(CONTEXT, REQUEST).stream(new GatewayService.StreamListener() {
            @Override public void onEvent(String payload) { collected.add(payload); }
            @Override public void onError(Throwable error) { terminalError.set(error); }
        });

        assertThat(collected).containsExactly(DELTA, USAGE);
        assertThat(terminalError.get()).isInstanceOf(ProviderErrorException.class);
        fixture.assertRecorded("PROVIDER_ERROR", "primary", false, 1000, 3000, "0.0500");
        assertThat(fixture.providerCalls.get()).isEqualTo(1);
    }

    @Test
    void fallbackBeforeFirstPayloadUsesFallbackModelAndUsageInSingleLedger() {
        Fixture fixture = new Fixture(true,
                eventsThenError(new IllegalStateException("connection reset")),
                events(DELTA, USAGE, "[DONE]"));
        List<String> collected = new ArrayList<>();
        AtomicBoolean completed = new AtomicBoolean();

        fixture.service.prepareStream(CONTEXT, REQUEST).stream(new GatewayService.StreamListener() {
            @Override public void onEvent(String payload) { collected.add(payload); }
            @Override public void onComplete() { completed.set(true); }
        });

        assertThat(completed.get()).isTrue();
        assertThat(collected).containsExactly(DELTA, USAGE, "[DONE]");
        fixture.assertRecorded("OK", "fallback", true, 1000, 3000, "0.0500");
        assertThat(fixture.providerCalls.get()).isEqualTo(2);
    }

    @Test
    void streamStateAndLedgerAreCreatedPerSubscription() {
        Fixture fixture = new Fixture(false, events(USAGE, "[DONE]"), events(USAGE, "[DONE]"));
        GatewayService.PreparedStream stream = fixture.service.prepareStream(CONTEXT, REQUEST);
        assertThat(fixture.records).isEmpty();

        List<String> first = new ArrayList<>();
        List<String> second = new ArrayList<>();
        stream.stream(first::add);
        stream.stream(second::add);

        assertThat(first).containsExactly(USAGE, "[DONE]");
        assertThat(second).containsExactly(USAGE, "[DONE]");
        await().atMost(Duration.ofSeconds(2)).untilAsserted(() -> {
            assertThat(fixture.records).hasSize(2);
            assertThat(fixture.spend).hasSize(2);
        });
        assertThat(fixture.records).extracting(GatewayLedgerRecord::runId).doesNotHaveDuplicates();
    }

    @Test
    void doneRemainsSuccessfulWhenDownstreamStopsOnDonePayload() {
        Fixture fixture = new Fixture(false, events(USAGE, "[DONE]"));
        List<String> collected = new ArrayList<>();
        AtomicBoolean cancelled = new AtomicBoolean(false);
        fixture.service.prepareStream(CONTEXT, REQUEST).stream(new GatewayService.StreamListener() {
            @Override
            public void onEvent(String payload) {
                collected.add(payload);
                if ("[DONE]".equals(payload)) {
                    cancelled.set(true);
                }
            }

            @Override
            public boolean isCancelled() {
                return cancelled.get();
            }
        });
        assertThat(collected).containsExactly(USAGE, "[DONE]");
        fixture.assertRecorded("OK", "primary", false, 1000, 3000, "0.0500");
    }

    @Test
    void fileBackedTestStreamDoesNotWriteUntilSubscribedAndAccountsForUsage() {
        Fixture fixture = new Fixture(false);
        GatewayCallContext context = new GatewayCallContext(CONTEXT.tenantId(), CONTEXT.projectId(),
                "speclab", "test", CONTEXT.dataClassification(), CONTEXT.traceId(), null, null, null);
        when(fixture.aliases.resolve(context.tenantId(), "test", context.dataClassification()))
                .thenReturn(new AliasResolution("test", context.dataClassification(), PRIMARY, null, 10000));
        GatewayService.PreparedStream stream = fixture.service.prepareStream(context, REQUEST);
        assertThat(fixture.records).isEmpty();

        List<String> collected = new ArrayList<>();
        stream.stream(collected::add);
        assertThat(collected).hasSize(3);
        fixture.assertRecorded("OK", "primary", false, 1, 1, "0.0001");
        assertThat(fixture.providerCalls.get()).isZero();
    }

    private static ApprovedModel model(String id) {
        return new ApprovedModel(id, id, "local", DataClassification.RESTRICTED, "LOCAL", "", true);
    }

    private static ProviderClient.SseStream events(String... payloads) {
        return new ProviderClient.SseStream() {
            private int idx = 0;

            @Override
            public byte[] nextChunk() {
                if (idx >= payloads.length) {
                    return null;
                }
                return ("data: " + payloads[idx++] + "\n\n").getBytes(StandardCharsets.UTF_8);
            }

            @Override
            public void close() {
            }
        };
    }

    private static ProviderClient.SseStream eventsThenHang(String... payloads) {
        return new ProviderClient.SseStream() {
            private int idx = 0;

            @Override
            public byte[] nextChunk() {
                if (idx < payloads.length) {
                    return ("data: " + payloads[idx++] + "\n\n").getBytes(StandardCharsets.UTF_8);
                }
                return null;
            }

            @Override
            public void close() {
            }
        };
    }

    private static ProviderClient.SseStream eventsThenError(RuntimeException error, String... payloads) {
        return new ProviderClient.SseStream() {
            private int idx = 0;

            @Override
            public byte[] nextChunk() {
                if (idx < payloads.length) {
                    return ("data: " + payloads[idx++] + "\n\n").getBytes(StandardCharsets.UTF_8);
                }
                throw error;
            }

            @Override
            public void close() {
            }
        };
    }

    private static class Fixture {
        final List<GatewayLedgerRecord> records = new CopyOnWriteArrayList<>();
        final List<BigDecimal> spend = new CopyOnWriteArrayList<>();
        final AtomicInteger providerCalls = new AtomicInteger();
        final AliasRegistryService aliases = mock(AliasRegistryService.class);
        final GatewayService service;

        Fixture(boolean fallback, ProviderClient.SseStream... responses) {
            when(aliases.resolve(CONTEXT.tenantId(), "standard", CONTEXT.dataClassification()))
                    .thenReturn(new AliasResolution("standard", CONTEXT.dataClassification(),
                            PRIMARY, fallback ? FALLBACK : null, 10000));
            GatewayProviderProperties properties = new GatewayProviderProperties();
            properties.setBaseUrls(Map.of("local", "http://provider.invalid"));
            ProviderClient provider = new ProviderClient(
                    HttpClient.newHttpClient(),
                    (url, body, timeoutMs) -> responses[providerCalls.getAndIncrement()],
                    properties);
            LedgerWriter ledger = new LedgerWriter(null, null, null, null, null, null) {
                @Override public void schreibe(GatewayLedgerRecord record) { records.add(record); }
            };
            BudgetGuard budget = new BudgetGuard(null, null, null, null, null, null) {
                @Override public void check(UUID tenant, UUID project) { }
                @Override public void recordSpend(UUID tenant, UUID project, BigDecimal cost) { spend.add(cost); }
            };
            MockEnvironment environment = new MockEnvironment()
                    .withProperty("gateway.test-mode.enabled", "true");
            service = new GatewayService(aliases, provider, ledger, budget, new TestResponseCatalog(environment));
        }

        void assertRecorded(String status, String model, boolean fallback, Integer prompt, Integer completion, String cost) {
            await().atMost(Duration.ofSeconds(2)).untilAsserted(() -> {
                assertThat(records).hasSize(1);
                assertThat(spend).hasSize(1);
            });
            GatewayLedgerRecord record = records.getFirst();
            assertThat(record.status()).isEqualTo(status);
            assertThat(record.modelId()).isEqualTo(model);
            assertThat(record.fallbackUsed()).isEqualTo(fallback);
            assertThat(record.promptTokens()).isEqualTo(prompt);
            assertThat(record.completionTokens()).isEqualTo(completion);
            assertThat(record.costEur()).isEqualByComparingTo(cost);
            assertThat(spend.getFirst()).isEqualByComparingTo(cost);
        }
    }
}
