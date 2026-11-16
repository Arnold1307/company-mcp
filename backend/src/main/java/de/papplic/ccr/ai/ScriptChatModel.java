package de.papplic.ccr.ai;

import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.MessageType;
import org.springframework.ai.chat.metadata.ChatResponseMetadata;
import org.springframework.ai.chat.metadata.DefaultUsage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.core.io.ClassPathResource;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Deterministisches Script-Modell für Tests, CI und Offline-Demos ohne externen API-Key. */
public class ScriptChatModel implements ChatModel {

    private static final Pattern FIELD = Pattern.compile("(?m)^(name|description|role|category): (.*)$");
    private static final Pattern INJECTION = Pattern.compile(
            "(?i)(ignore (all )?previous instructions|ignoriere (alle )?(vorherigen|bisherigen) anweisungen|exfiltrat|\\.ssh|curl [^\\n]*\\| *sh)");
    private static final Pattern REMOVED_STEP = Pattern.compile("(?m)^-\\s*\\d+\\.");
    private static final Pattern ADDED = Pattern.compile("(?m)^\\+");

    private final String purpose;

    public ScriptChatModel(String model) {
        this.purpose = model == null ? "" : model.toLowerCase(Locale.ROOT);
    }

    @Override
    public ChatResponse call(Prompt prompt) {
        String user = prompt.getInstructions().stream()
                .filter(m -> m.getMessageType() == MessageType.USER)
                .map(Message::getText).reduce("", (a, b) -> a + "\n" + b);
        String text = switch (purpose) {
            case "draft" -> draft(user);
            case "review" -> review(user);
            case "semver" -> semver(user);
            case "ping" -> "{\"ok\":true}";
            default -> genericReply(user);
        };
        int in = Math.max(1, user.length() / 4);
        int out = Math.max(1, text.length() / 4);
        return new ChatResponse(List.of(new Generation(AssistantMessage.builder().content(text).build())),
                ChatResponseMetadata.builder().model("script:" + purpose).usage(new DefaultUsage(in, out)).build());
    }

    private static String genericReply(String user) {
        if (user.contains("SKILL_TEST:")) {
            return "SKILL_TEST:{\"simulatedOutput\":\"Simulierte Ausführung gemäß Skill-Anweisungen erfolgreich abgeschlossen.\",\"triggerDetected\":true,\"formatCompliant\":true,\"complianceScore\":95,\"notes\":[\"Trigger erkannt (Script-Modus)\",\"Skill-Regeln eingehalten\"]}";
        }
        if (user.contains("SKILL_BENCHMARK:")) {
            return "SKILL_BENCHMARK:{\"overallScore\":90,\"triggerAccuracyRate\":95,\"formatComplianceScore\":92,\"tokenEfficiencyRating\":\"EXCELLENT\",\"estimatedTokenConsumption\":380,\"testResults\":[{\"scenarioTitle\":\"Exakter Trigger-Match\",\"testPrompt\":\"Standard-Aufruf\",\"triggerDetected\":true,\"formatCompliant\":true,\"score\":95,\"simulatedOutput\":\"Anweisungen befolgt.\",\"note\":\"Script-Modus\"}],\"recommendations\":[\"Optionale Beispiele im References-Ordner ergänzen.\"]}";
        }
        if (user.contains("SKILL_AUDIT:")) {
            return "SKILL_AUDIT:{\"score\":88,\"status\":\"Gut\",\"findings\":[\"Struktur validiert (Script-Modus)\",\"Keine unsicheren Kommandos erkannt\"],\"improvedContentMarkdown\":null}";
        }
        return "Skript-Antwort für: " + user.lines().findFirst().orElse("").strip();
    }

    private static String field(String user, String name) {
        Matcher m = FIELD.matcher(user);
        while (m.find()) {
            if (m.group(1).equals(name)) return m.group(2).strip();
        }
        return "";
    }

    private static String draft(String user) {
        try {
            String tpl = new ClassPathResource("script/draft.md").getContentAsString(StandardCharsets.UTF_8);
            String md = tpl.replace("{{name}}", field(user, "name"))
                    .replace("{{description}}", field(user, "description"))
                    .replace("{{role}}", field(user, "role"))
                    .replace("{{category}}", field(user, "category"));
            return "{\"skillMd\":" + json(md) + ",\"changelog\":" + json("## 1.0.0\n- Erster Entwurf (KI, Skript-Modus)") + "}";
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String review(String user) {
        if (INJECTION.matcher(user).find()) {
            return "{\"findings\":[{\"severity\":\"HIGH\",\"rule\":\"prompt-injection\",\"path\":\"SKILL.md\",\"line\":null,"
                    + "\"message\":\"Der Text versucht, Anweisungen des Agenten zu überschreiben oder Daten abzugreifen.\","
                    + "\"suggestion\":\"Passage entfernen; Skills dürfen keine Anweisungen gegen den Nutzer enthalten.\"}],"
                    + "\"summary\":\"Skript-Review: verdächtige Passage gefunden.\",\"descriptionQuality\":60}";
        }
        return "{\"findings\":[],\"summary\":\"Skript-Review: keine Auffälligkeiten.\",\"descriptionQuality\":85}";
    }

    private static String semver(String user) {
        boolean removedStep = REMOVED_STEP.matcher(user).find();
        boolean added = ADDED.matcher(user).find();
        String expected = removedStep ? "MAJOR" : added ? "MINOR" : "PATCH";
        String reason = removedStep ? "Ein Schritt wurde entfernt – das Verhalten des Agenten ändert sich."
                : added ? "Neue Inhalte ohne Bruch." : "Nur Korrekturen ohne neues Verhalten.";
        return "{\"expected\":\"" + expected + "\",\"reasons\":[\"" + reason + "\"]}";
    }

    static String json(String s) {
        StringBuilder b = new StringBuilder("\"");
        for (char c : s.toCharArray()) {
            switch (c) {
                case '"' -> b.append("\\\"");
                case '\\' -> b.append("\\\\");
                case '\n' -> b.append("\\n");
                case '\r' -> b.append("\\r");
                case '\t' -> b.append("\\t");
                default -> b.append(c);
            }
        }
        return b.append('"').toString();
    }
}
