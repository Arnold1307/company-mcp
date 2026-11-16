package de.papplic.ccr.ai;

import de.papplic.ccr.ai.AiModels.ResolvedRoute;
import de.papplic.ccr.common.AiBudgetExceededException;
import de.papplic.ccr.common.AiUnavailableException;
import de.papplic.ccr.common.events.GovernanceEvents.AiInvoked;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.converter.BeanOutputConverter;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Component
public class StructuredCaller {

    private static final Logger log = LoggerFactory.getLogger(StructuredCaller.class);
    private final ModelRegistry registry;
    private final AiRouteService routes;
    private final AiBudgetService budget;
    private final ApplicationEventPublisher events;
    private final Validator validator;

    public StructuredCaller(ModelRegistry registry, AiRouteService routes, AiBudgetService budget,
                            ApplicationEventPublisher events, Validator validator) {
        this.registry = registry;
        this.routes = routes;
        this.budget = budget;
        this.events = events;
        this.validator = validator;
    }

    public <T> T call(UUID tenantId, AiPurpose purpose, UUID actorId, String system, String user, Class<T> type) {
        budget.check(tenantId, actorId);
        ResolvedRoute route = routes.route(tenantId, purpose);
        try {
            return attempt(tenantId, purpose, actorId, route.provider(), route.model(), route, system, user, type);
        } catch (AiBudgetExceededException e) {
            throw e;
        } catch (RuntimeException primary) {
            if (!route.hasFallback()) {
                throw unavailable(purpose);
            }
            log.warn("KI-Route {} fehlgeschlagen ({}), nutze Ersatzroute {}", purpose, primary.getMessage(),
                    route.fallbackProvider());
            try {
                return attempt(tenantId, purpose, actorId, route.fallbackProvider(), route.fallbackModel(), route, system, user, type);
            } catch (RuntimeException fallback) {
                throw unavailable(purpose);
            }
        }
    }

    private static AiUnavailableException unavailable(AiPurpose purpose) {
        return new AiUnavailableException("Die KI ist gerade nicht verfügbar (" + purpose + "). Bitte später erneut versuchen.");
    }

    private <T> T attempt(UUID tenantId, AiPurpose purpose, UUID actorId, String provider, String model,
                          ResolvedRoute params, String system, String user, Class<T> type) {
        BeanOutputConverter<T> converter = new BeanOutputConverter<>(type);
        ChatClient client = ChatClient.create(registry.chat(provider, model, params));
        String sys = system + "\n\nAntwortformat:\n" + converter.getFormat();
        String hint = null;
        for (int i = 0; i < 2; i++) {
            String userText = hint == null ? user
                    : user + "\n\nDeine letzte Antwort war ungültig: " + hint
                    + "\nAntworte ausschließlich mit gültigem JSON gemäß Schema.";
            ChatResponse response;
            try {
                response = client.prompt().system(sys).user(userText).call().chatResponse();
            } catch (RuntimeException e) {
                publish(tenantId, actorId, purpose, provider, model, 0, 0, "FAILURE");
                throw e;
            }
            Usage usage = response == null || response.getMetadata() == null ? null : response.getMetadata().getUsage();
            long in = usage == null || usage.getPromptTokens() == null ? 0 : usage.getPromptTokens();
            long out = usage == null || usage.getCompletionTokens() == null ? 0 : usage.getCompletionTokens();
            String text = response == null || response.getResult() == null ? ""
                    : response.getResult().getOutput().getText();
            try {
                T value = converter.convert(stripFences(text));
                if (value == null) throw new IllegalArgumentException("leere Antwort");
                Set<ConstraintViolation<T>> violations = validator.validate(value);
                if (!violations.isEmpty()) {
                    throw new IllegalArgumentException(violations.stream()
                            .map(v -> v.getPropertyPath() + " " + v.getMessage()).collect(Collectors.joining("; ")));
                }
                publish(tenantId, actorId, purpose, provider, model, in, out, "SUCCESS");
                return value;
            } catch (RuntimeException parse) {
                publish(tenantId, actorId, purpose, provider, model, in, out, "FAILURE");
                String msg = parse.getMessage() == null ? "kein gültiges JSON" : parse.getMessage();
                hint = msg.lines().findFirst().orElse("kein gültiges JSON");
            }
        }
        throw new IllegalStateException("Antwort zweimal ungültig");
    }

    private void publish(UUID tenantId, UUID actorId, AiPurpose purpose, String provider, String model,
                         long in, long out, String outcome) {
        BigDecimal cost = budget.record(tenantId, actorId, provider, model, purpose.name(), in, out);
        events.publishEvent(new AiInvoked(tenantId, actorId, purpose.name(), provider, model, in, out,
                cost.toPlainString(), outcome));
    }

    public static String stripFences(String text) {
        String t = text == null ? "" : text.strip();
        if (t.startsWith("```")) {
            t = t.replaceFirst("^```[a-zA-Z]*\\s*", "");
            int end = t.lastIndexOf("```");
            if (end >= 0) t = t.substring(0, end);
        }
        return t.strip();
    }
}
