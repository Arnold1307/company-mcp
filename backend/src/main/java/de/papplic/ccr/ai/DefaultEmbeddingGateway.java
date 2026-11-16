package de.papplic.ccr.ai;

import de.papplic.ccr.ai.AiModels.Embedding;
import de.papplic.ccr.ai.AiModels.ResolvedRoute;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.Optional;
import java.util.UUID;

@Service
public class DefaultEmbeddingGateway implements EmbeddingGateway {

    private static final Logger log = LoggerFactory.getLogger(DefaultEmbeddingGateway.class);
    private final ModelRegistry registry;
    private final AiRouteService routes;

    public DefaultEmbeddingGateway(ModelRegistry registry, AiRouteService routes) {
        this.registry = registry;
        this.routes = routes;
    }

    @Override
    public Optional<Embedding> embed(UUID tenantId, String text) {
        ResolvedRoute r = routes.route(tenantId, AiPurpose.EMBEDDING);
        try {
            float[] v = registry.embedding(r.provider(), r.model(), r.timeoutSeconds()).embed(text == null ? "" : text);
            return v == null || v.length == 0 ? Optional.empty() : Optional.of(new Embedding(r.provider() + ":" + r.model(), v));
        } catch (RuntimeException e) {
            log.warn("Embedding nicht verfügbar ({}): {}", r.provider(), e.getMessage());
            return Optional.empty();
        }
    }

    @Override
    public String activeModelKey(UUID tenantId) {
        ResolvedRoute r = routes.route(tenantId, AiPurpose.EMBEDDING);
        return r.provider() + ":" + r.model();
    }
}
