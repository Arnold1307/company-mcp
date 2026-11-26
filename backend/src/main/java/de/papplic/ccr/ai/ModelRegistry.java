package de.papplic.ccr.ai;

import de.papplic.ccr.ai.AiModels.ResolvedRoute;
import de.papplic.ccr.common.BadInputException;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Component
public class ModelRegistry {

    private final AiProperties props;
    private final InternalAiGatewayHeaders gateway;
    private final Map<String, ChatModel> chat = new ConcurrentHashMap<>();
    private final Map<String, EmbeddingModel> embed = new ConcurrentHashMap<>();

    public ModelRegistry(AiProperties props, InternalAiGatewayHeaders gateway) {
        this.props = props;
        this.gateway = gateway;
    }

    public AiProperties.Provider provider(String name) {
        AiProperties.Provider p = name == null ? null : props.providers().get(name);
        if (p == null) {
            throw new BadInputException("UNKNOWN_PROVIDER", "Unbekannter KI-Anbieter „" + name + "“.");
        }
        if (!p.dataBoundary().within(props.maxDataBoundary())) {
            throw new BadInputException("DATA_BOUNDARY", "Anbieter „" + name + "“ (" + p.dataBoundary()
                    + ") überschreitet die erlaubte Datenabfluss-Grenze " + props.maxDataBoundary() + ".");
        }
        return p;
    }

    public ChatModel chat(String provider, String model, ResolvedRoute params) {
        AiProperties.Provider p = provider(provider);
        String key = provider + "|" + model + "|" + params.temperature() + "|" + params.maxTokens() + "|" + params.timeoutSeconds();
        return chat.computeIfAbsent(key, k -> ProviderFactory.chat(p, model, params.temperature(), params.maxTokens(),
                params.timeoutSeconds(), gateway));
    }

    public EmbeddingModel embedding(String provider, String model, Integer timeoutSeconds) {
        AiProperties.Provider p = provider(provider);
        return embed.computeIfAbsent(provider + "|" + model,
                k -> ProviderFactory.embedding(p, model, timeoutSeconds, gateway));
    }

    public AiProperties.Price price(String provider, String model) {
        AiProperties.Provider p = props.providers().get(provider);
        return p == null ? null : p.prices().get(model);
    }
}
