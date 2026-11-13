package de.papplic.ccr.gateway;

import de.papplic.ccr.models.ApprovedModel;
import de.papplic.ccr.models.DataClassification;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.core.io.buffer.DefaultDataBufferFactory;
import org.springframework.http.HttpStatus;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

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
        StepVerifier.create(fixture.service.streamChatCompletions(CONTEXT, REQUEST))
                .expectNext(DELTA, USAGE, "[DONE]").verifyComplete();

        fixture.assertRecorded("OK", "primary", false, 1000, 3000, "0.0500");
        assertThat(fixture.records.getFirst().traceId()).isEqualTo(CONTEXT.traceId());
        assertThat(fixture.records.getFirst().promptSha256()).isEqualTo("a".repeat(64));
    }

    @Test
    void cancellationRecordsOnePartialRunAndKnownUsageSpend() {
        Fixture fixture = new Fixture(false, events(USAGE).concatWith(Flux.never()));
        StepVerifier.create(fixture.service.streamChatCompletions(CONTEXT, REQUEST))
                .expectNext(USAGE).thenCancel().verify(Duration.ofSeconds(2));
        fixture.assertRecorded("CANCELLED", "primary", false, 1000, 3000, "0.0500");
    }

    @Test
    void failureAfterPayloadNeverReplaysFallbackAndRecordsKnownUsage() {
        Fixture fixture = new Fixture(true,
                events(DELTA, USAGE).concatWith(Flux.error(new IllegalStateException("connection reset"))),
                events("duplicate", "[DONE]"));
        StepVerifier.create(fixture.service.streamChatCompletions(CONTEXT, REQUEST))
                .expectNext(DELTA, USAGE).expectError(ProviderErrorException.class).verify();
        fixture.assertRecorded("PROVIDER_ERROR", "primary", false, 1000, 3000, "0.0500");
        assertThat(fixture.providerCalls.get()).isEqualTo(1);
    }

    @Test
    void fallbackBeforeFirstPayloadUsesFallbackModelAndUsageInSingleLedger() {
        Fixture fixture = new Fixture(true,
                Flux.error(new IllegalStateException("connection reset")), events(DELTA, USAGE, "[DONE]"));
        StepVerifier.create(fixture.service.streamChatCompletions(CONTEXT, REQUEST))
                .expectNext(DELTA, USAGE, "[DONE]").verifyComplete();
        fixture.assertRecorded("OK", "fallback", true, 1000, 3000, "0.0500");
        assertThat(fixture.providerCalls.get()).isEqualTo(2);
    }

    @Test
    void streamStateAndLedgerAreCreatedPerSubscription() {
        Fixture fixture = new Fixture(false, events(USAGE, "[DONE]"), events(USAGE, "[DONE]"));
        Flux<String> stream = fixture.service.streamChatCompletions(CONTEXT, REQUEST);
        assertThat(fixture.records).isEmpty();
        StepVerifier.create(stream).expectNext(USAGE, "[DONE]").verifyComplete();
        StepVerifier.create(stream).expectNext(USAGE, "[DONE]").verifyComplete();
        await().atMost(Duration.ofSeconds(2)).untilAsserted(() -> {
            assertThat(fixture.records).hasSize(2);
            assertThat(fixture.spend).hasSize(2);
        });
        assertThat(fixture.records).extracting(GatewayLedgerRecord::runId).doesNotHaveDuplicates();
    }

    @Test
    void doneRemainsSuccessfulWhenDownstreamStopsOnDonePayload() {
        Fixture fixture = new Fixture(false, events(USAGE, "[DONE]"));
        StepVerifier.create(fixture.service.streamChatCompletions(CONTEXT, REQUEST).takeUntil("[DONE]"::equals))
                .expectNext(USAGE, "[DONE]").verifyComplete();
        fixture.assertRecorded("OK", "primary", false, 1000, 3000, "0.0500");
    }

    @Test
    void fileBackedTestStreamDoesNotWriteUntilSubscribedAndAccountsForUsage() {
        Fixture fixture = new Fixture(false);
        GatewayCallContext context = new GatewayCallContext(CONTEXT.tenantId(), CONTEXT.projectId(),
                "speclab", "test", CONTEXT.dataClassification(), CONTEXT.traceId(), null, null, null);
        when(fixture.aliases.resolve(context.tenantId(), "test", context.dataClassification()))
                .thenReturn(new AliasResolution("test", context.dataClassification(), PRIMARY, null, 10000));
        Flux<String> stream = fixture.service.streamChatCompletions(context, REQUEST);
        assertThat(fixture.records).isEmpty();
        StepVerifier.create(stream).expectNextCount(3).verifyComplete();
        fixture.assertRecorded("OK", "primary", false, 1, 1, "0.0001");
        assertThat(fixture.providerCalls.get()).isZero();
    }

    private static ApprovedModel model(String id) {
        return new ApprovedModel(id, id, "local", DataClassification.RESTRICTED, "LOCAL", "", true);
    }

    private static Flux<DataBuffer> events(String... payloads) {
        return Flux.fromArray(payloads).map(payload -> DefaultDataBufferFactory.sharedInstance.wrap(
                ("data: " + payload + "\n\n").getBytes(StandardCharsets.UTF_8)));
    }

    private static class Fixture {
        final List<GatewayLedgerRecord> records = new CopyOnWriteArrayList<>();
        final List<BigDecimal> spend = new CopyOnWriteArrayList<>();
        final AtomicInteger providerCalls = new AtomicInteger();
        final AliasRegistryService aliases = mock(AliasRegistryService.class);
        final GatewayService service;

        @SafeVarargs
        Fixture(boolean fallback, Flux<DataBuffer>... responses) {
            when(aliases.resolve(CONTEXT.tenantId(), "standard", CONTEXT.dataClassification()))
                    .thenReturn(new AliasResolution("standard", CONTEXT.dataClassification(),
                            PRIMARY, fallback ? FALLBACK : null, 10000));
            GatewayProviderProperties properties = new GatewayProviderProperties();
            properties.setBaseUrls(Map.of("local", "http://provider.invalid"));
            ProviderClient provider = new ProviderClient(WebClient.builder().exchangeFunction(request -> {
                Flux<DataBuffer> body = responses[providerCalls.getAndIncrement()];
                return Mono.just(ClientResponse.create(HttpStatus.OK)
                        .header("Content-Type", "text/event-stream").body(body).build());
            }), properties);
            LedgerWriter ledger = new LedgerWriter(null, null, null, null) {
                @Override public void writeAsync(GatewayLedgerRecord record) { records.add(record); }
            };
            BudgetGuard budget = new BudgetGuard(null, null, null, null) {
                @Override public void check(UUID tenant, UUID project) { }
                @Override public void recordSpend(UUID tenant, UUID project, BigDecimal cost) { spend.add(cost); }
            };
            MockEnvironment environment = new MockEnvironment();
            environment.setActiveProfiles("test");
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
