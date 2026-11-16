package de.adesso.ccr.ai;

import de.adesso.ccr.ai.AiModels.Embedding;

import java.util.Optional;
import java.util.UUID;

public interface EmbeddingGateway {
    Optional<Embedding> embed(UUID tenantId, String text);
    String activeModelKey(UUID tenantId);
}
