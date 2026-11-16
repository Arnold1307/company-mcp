package de.papplic.ccr.ai;

import org.springframework.core.io.ClassPathResource;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

final class PromptTemplates {
    private PromptTemplates() {}

    static String load(String name) {
        try {
            return new ClassPathResource("prompts/" + name + ".st").getContentAsString(StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException("Prompt-Vorlage fehlt: " + name, e);
        }
    }
}
