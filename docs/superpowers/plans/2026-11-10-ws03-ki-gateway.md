# WS-03 KI-Gateway Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** company-mcp becomes the only path to LLMs via OpenAI/Anthropic-compatible `/llm/v1/*`, with alias resolution, data-class gates, euro budgets, and a run ledger.

**Architecture:** New `gateway/` package beside `models/` and `analytics/`. Existing `tpr_model_approval` stays the approval source; new tables map alias × tenant × data class → approved model (+ fallback, timeout) and allowed providers per data class. Gateway resolves, checks, calls Spring AI / HTTP provider, writes ledger asynchronously.

**Tech Stack:** Spring Boot 4, Spring AI 2.0.2, Flyway, JPA/native SQL + RLS, WireMock (tests), Bucket4j (rate limit), existing `DataClassification` enum.

**Spec:** `C:\Develop\SDLC\sdlc-plattform\specs\03-ki-gateway.md` · Tasks: `sdlc-plattform/tasks/03-ki-gateway.md`

## Global Constraints

- Package root: `de.papplic.ccr.gateway` (same style as `models`, `analytics`).
- Header `X-SDLC-Data-Class` values from spec (`oeffentlich`/`intern`/`vertraulich`/`personenbezogen`) map to existing enum: `PUBLIC`/`INTERNAL`/`CONFIDENTIAL`/`RESTRICTED`. Missing header → `CONFIDENTIAL` (vertraulich), not `INTERNAL`.
- Error codes as strings in JSON body: `UNKNOWN_ALIAS`, `DATA_CLASS_NOT_ALLOWED`, `BUDGET_EXCEEDED`, `PROVIDER_ERROR`.
- No prompt/response plaintext in ledger; optional `prompt_sha256` only.
- Commits only when the user asks; do not claim unrun tests.
- Next Flyway version after V15 is **V16** (`V16__gateway_alias_registry.sql`). Pre-existing duplicate `V12__*` files stay untouched unless Flyway fails.
- Anbieterschlüssel only in company-mcp (AK-5); consumer cutover is Tasks 11–14.

## Review Focus

- Missing `X-SDLC-Data-Class` must default to vertraulich/`CONFIDENTIAL`, not the old `DataClassification.parse` INTERNAL default.
- Alias resolves to a model whose provider is not allowed for the data class → 403 before any provider HTTP call.
- Alias `test` never calls a provider (file-backed responses).
- Budget check runs before provider call; exhausted budget → 429 with zero provider traffic.
- Fallback model used only when registry lists it for the same data class; ledger sets `fallback_used=true`.

---

### Task 1: Alias registry (T1)

**Files:**
- Create: `backend/src/main/resources/db/migration/V16__gateway_alias_registry.sql`
- Create: `backend/src/main/java/de/papplic/ccr/gateway/GatewayDataClass.java`
- Create: `backend/src/main/java/de/papplic/ccr/gateway/ModelAlias.java`
- Create: `backend/src/main/java/de/papplic/ccr/gateway/AliasResolution.java`
- Create: `backend/src/main/java/de/papplic/ccr/gateway/UnknownAliasException.java`
- Create: `backend/src/main/java/de/papplic/ccr/gateway/DataClassNotAllowedException.java`
- Create: `backend/src/main/java/de/papplic/ccr/gateway/AliasRegistryService.java`
- Create: `backend/src/test/java/de/papplic/ccr/gateway/AliasRegistryServiceTest.java`
- Modify: `backend/src/main/java/de/papplic/ccr/portal/GlobalExceptionHandler.java` (map new exceptions → 404/403 with codes)

**Interfaces:**
- Consumes: `ModelRegistryService.findModel`, `ApprovedModel`, `TenantContext`, `TransactionTemplate`
- Produces:
  - `GatewayDataClass.parseHeader(String) → DataClassification` (default CONFIDENTIAL)
  - `AliasRegistryService.resolve(UUID tenantId, String alias, DataClassification dataClass) → AliasResolution`
  - `AliasResolution(alias, ApprovedModel model, ApprovedModel fallbackOrNull, int timeoutMs, boolean providerAllowed)`
  - throws `UnknownAliasException` / `DataClassNotAllowedException`

**Schema (V16):**
- `tpr_model_alias(tenant_id, alias, data_classification, model_id, fallback_model_id NULL, timeout_ms NOT NULL DEFAULT 60000, PRIMARY KEY (tenant_id, alias, data_classification))` + RLS
- `tpr_provider_allowance(tenant_id, data_classification, provider, PRIMARY KEY (tenant_id, data_classification, provider))` + RLS
- Seed papplic: aliases `standard`→`gpt-4o` (INTERNAL), `standard`→`azure/gpt-4o` (CONFIDENTIAL), `gruendlich`→`aws/claude-3-5-sonnet` (CONFIDENTIAL), `schnell`→`ollama/mistral` (RESTRICTED), `test`→`ollama/llama3` (all classes used in tests); providers: OpenAI/Anthropic for PUBLIC+INTERNAL; Azure OpenAI + AWS Bedrock for CONFIDENTIAL; Ollama (Local)/Local Cluster for RESTRICTED (+ CONFIDENTIAL local if needed)

- [x] **Step 1: Write failing tests** in `AliasRegistryServiceTest` / `GatewayDataClassTest`
- [x] **Step 2: Run** — first FAIL (missing classes / Docker / Flyway V12 dup)
- [x] **Step 3: Add V16 + types + `AliasRegistryService.resolve`**; fix merge: Lombok APT path, `ResolutionCache` dup, `V12__audit_event` → `V12_1__`
- [x] **Step 4: Re-run tests — PASS 13/13**
- [ ] **Step 5: Commit only when user asks**

---

### Task 2: Chat completions non-streaming (T2)

**Files:**
- Create: `gateway/ChatCompletionsController.java`, `GatewayService.java`, `OpenAiChatRequest.java`, `OpenAiChatResponse.java`, `GatewayErrorBody.java`
- Create: `gateway/ProviderClient.java` (HTTP to provider base URL; WireMock in tests)
- Test: `gateway/ChatCompletionsControllerTest.java` with WireMock
- Modify: `SecurityConfig` / service-token path so `/llm/v1/**` accepts service token (same pattern as analytics)

**Interfaces:**
- `GatewayService.chatCompletions(tenantId, clientId, headers, OpenAiChatRequest) → OpenAiChatResponse`
- Uses `AliasRegistryService.resolve`; model field of request = **alias**
- AK-2 test name: `personalDataToDisallowedProviderIs403` — WireMock verify zero requests

---

### Task 3: Streaming + tools (T3)

SSE passthrough; tool_calls in OpenAI shape. Test ordered chunks + one tool-call response.

- [x] `ProviderClient.streamChatCompletions` + SSE data-payload extraction
- [x] Tools/`tool_choice` on request; `tool_calls` on message response
- [x] Tests: `stream_returnsSseChunksInOrder`, `toolCallResponse_hasOpenAiStructure`, `ProviderClientSseParseTest`
- [ ] Commit only when user asks

---

### Task 4: Ledger + `llm.run` (T4) ✅

Extend run-cost / ledger columns: `data_class`, `alias`, `trace_id`, `spec_ref`, `task_ref`, `prompt_sha256`, `fallback_used`. Async `LedgerWriter`. Emit `sdlc-event/v1` type `llm.run`. AK-1 integration test with WireMock.

Done: Flyway `V17__gateway_run_ledger.sql`; `LedgerWriter` (virtual-thread async) + `LlmRunEventBuffer`; headers `X-SDLC-Source` / `traceparent`; `ChatCompletionsControllerTest.gruendlichFromSpeclab_writesLedgerAndLlmRunWithoutPlaintext` + `LedgerSupportTest` (5).

---

### Task 5: Budgets (T5) ✅

Table `tpr_llm_budget(tenant_id, project_id, year_month, limit_eur, spent_eur)`. `BudgetGuard.check` before call; warn event at 80%; `exhaustedBudgetIs429` for AK-3.

Done: Flyway `V18__llm_budget.sql`; `BudgetGuard` + `BudgetExceededException` (429); `budget.warning` via `BudgetEventBuffer` when spend crosses 80%; header `X-SDLC-Project-Id`; tests `BudgetGuardTest` 3 + `exhaustedBudgetIs429`.

---

### Task 6: Rate limit (T6) ✅

`RateLimitFilter` on `/llm/v1/**` (Bucket4j), `Retry-After` header.

Done: Fixed-window `RateLimitFilter` (same pattern as `RateLimitingWebFilter`; no Bucket4j dep). Key = `X-SDLC-Source`(+tenant) else IP. Config `gateway.rate-limit.requests-per-minute` (default 120; tests 10000). Code `RATE_LIMIT_EXCEEDED` + `Retry-After: 60`. `RateLimitFilterTest` 5/5.

---

### Task 7: Failures + fallback (T7) ✅

Timeout → 502 `PROVIDER_ERROR`; if fallback configured and allowed, retry once; ledger `fallback_used`.

Done: `GatewayService` retries once on `ProviderErrorException` when `AliasResolution.fallback()` is set (already data-class/provider gated in registry). Non-stream + stream `onErrorResume`. Tests: `providerTimeoutWithoutFallback_is502`, `providerTimeoutWithFallback_usesFallbackAndMarksLedger`.

---

### Task 8: embeddings, models, messages, alias `test` (T8) ✅

Controllers + file-backed `test` responses under `classpath:gateway/test-responses/`.

Done: `EmbeddingsController`, `ModelsController`, `MessagesController`, `TestResponseCatalog`. `GatewayEndpointsTest` covers provider forward, file-backed alias `test` (no provider call), model listing, and Anthropic `messages`.

---

### Task 9: Load test (T9)

`company-mcp/perf/` k6 or Postman; median overhead &lt; 30 ms vs WireMock direct.

---

### Task 10: `model.changed` (T10) ✅

On registry/alias PUT, emit event with old and new model ids.

Done: `PUT /api/v1/models/registry` with `alias` retargets that alias in `maxClassification` and, when the model id changes, stores `model.changed` (`old_model_id`, `new_model_id`) in `sdlc_event`. The next `AliasRegistryService.resolve` uses the new model without a restart. Test: `registry_aliasChange_emitsModelChangedAndNextResolveUsesNewModel`.

---

### Task 11: SpecLab cutover (T11) ✅

`SPECLAB_AI_PROVIDER=gateway` calls company-mcp `POST {base}/chat/completions` (OpenAI-compatible). Fail-fast without base URL, service token, or tenant UUID. `golden-path` still uses `ScriptedLlmGateway`. Default provider stays `anthropic`.

Done: `GatewayLlmGateway`, `AiConfig` branch, catalog allows `gateway` only when that provider is active. Tests: `AiConfigFailFastTest` 7/7, `GatewayLlmGatewayTest` 1/1, `ModelSelectionTest` 5/5.

### Tasks 12–14: Remaining consumer cutover + key scrub

ACTOR, Pontix, contextchat, company-brain, ai-learning, company-skill-path, KANON → `base-url` to gateway; `sdlc-plattform/scripts/check-no-provider-keys.sh`.

---

## Spec coverage

| Spec | Tasks |
|---|---|
| A-1 API surface | 2, 3, 8 |
| A-2 aliases | 1 |
| A-3 data class | 1, 2 |
| A-4 ledger | 4 |
| A-5 `llm.run` | 4 |
| A-6 budgets | 5 |
| A-7 rate limit | 6 |
| A-8 keys only in mcp | 14 |
| A-9 failure/fallback | 7 |
| A-10 test alias | 8 |
| AK-1…5 | 2, 4, 5, 10, 11, 14 |
