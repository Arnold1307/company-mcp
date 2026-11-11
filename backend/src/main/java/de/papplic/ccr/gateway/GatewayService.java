package de.papplic.ccr.gateway;

import de.papplic.ccr.models.DataClassification;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;

import java.util.UUID;

@Service
@RequiredArgsConstructor
public class GatewayService {

    private final AliasRegistryService aliasRegistryService;
    private final ProviderClient providerClient;

    public OpenAiChatResponse chatCompletions(
            UUID tenantId,
            String alias,
            DataClassification dataClass,
            OpenAiChatRequest request) {
        AliasResolution resolved = resolve(tenantId, alias, dataClass, request);
        return providerClient.chatCompletions(resolved.model(), request, resolved.timeoutMs());
    }

    public Flux<String> streamChatCompletions(
            UUID tenantId,
            String alias,
            DataClassification dataClass,
            OpenAiChatRequest request) {
        AliasResolution resolved = resolve(tenantId, alias, dataClass, request);
        return providerClient.streamChatCompletions(resolved.model(), request, resolved.timeoutMs());
    }

    private AliasResolution resolve(
            UUID tenantId,
            String alias,
            DataClassification dataClass,
            OpenAiChatRequest request) {
        String effectiveAlias = (alias != null && !alias.isBlank())
                ? alias
                : (request != null ? request.model() : null);
        return aliasRegistryService.resolve(tenantId, effectiveAlias, dataClass);
    }
}
