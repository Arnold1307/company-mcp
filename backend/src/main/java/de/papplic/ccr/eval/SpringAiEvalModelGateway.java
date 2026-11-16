package de.papplic.ccr.eval;

import de.papplic.ccr.ai.AiModels.ResolvedRoute;
import de.papplic.ccr.ai.ModelRegistry;
import de.papplic.ccr.eval.EvalProperties.EvalProvider;
import lombok.RequiredArgsConstructor;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.stereotype.Component;

import java.util.Locale;

@Component
@RequiredArgsConstructor
public class SpringAiEvalModelGateway implements EvalModelGateway {

    private final ModelRegistry modelRegistry;

    @Override
    public String complete(EvalProvider provider, String model, String system, String user) {
        String providerKey = switch (provider) {
            case SCRIPT -> "script";
            case ANTHROPIC -> "anthropic";
            case OPENAI -> "openai";
        };
        if (provider == EvalProvider.SCRIPT) {
            return deterministicEvalReply(system, user, model);
        }
        ChatModel chatModel = modelRegistry.chat(
                providerKey,
                model,
                new ResolvedRoute(providerKey, model, 0.2, 2000, 60, null, null));
        return ChatClient.create(chatModel)
                .prompt()
                .system(system)
                .user(user)
                .call()
                .content();
    }

    private static String deterministicEvalReply(String skillMarkdown, String userPrompt, String model) {
        String md = skillMarkdown == null ? "" : skillMarkdown;
        String firstHeading = md.lines()
                .filter(l -> l.startsWith("#"))
                .findFirst()
                .orElse("Skill Guidance");
        return "Eval (" + model + "): " + firstHeading.replaceFirst("^#+\\s*", "")
                + "\nAnfrage: " + (userPrompt == null ? "" : userPrompt.trim())
                + "\nKontext aus Skill angewendet (" + md.toLowerCase(Locale.ROOT).lines().count() + " Zeilen).";
    }
}
