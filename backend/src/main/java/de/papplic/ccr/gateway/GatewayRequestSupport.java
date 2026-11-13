package de.papplic.ccr.gateway;

import de.papplic.ccr.models.DataClassification;

import java.util.List;
import java.util.Locale;
import java.util.UUID;

final class GatewayRequestSupport {

    private GatewayRequestSupport() {
    }

    static GatewayCallContext context(
            UUID tenantId,
            UUID projectId,
            String sourceSystem,
            String alias,
            String dataClassHeader,
            String traceparent,
            String traceIdHeader,
            String specRef,
            String taskRef,
            String promptSha256) {
        DataClassification dataClass = GatewayDataClass.parseHeader(dataClassHeader);
        return new GatewayCallContext(
                tenantId,
                projectId,
                normalizeSource(sourceSystem),
                alias,
                dataClass,
                TraceIds.resolve(traceparent, traceIdHeader),
                blankToNull(specRef),
                blankToNull(taskRef),
                promptSha256);
    }

    static String normalizeSource(String sourceSystem) {
        if (sourceSystem == null || sourceSystem.isBlank()) {
            return "gateway";
        }
        return sourceSystem.trim().toLowerCase(Locale.ROOT);
    }

    static String blankToNull(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim();
    }

    static String promptShaFromMessages(List<OpenAiChatMessage> messages) {
        return PromptHasher.sha256Messages(messages);
    }
}
