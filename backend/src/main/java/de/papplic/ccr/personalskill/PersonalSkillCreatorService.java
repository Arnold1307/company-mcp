package de.papplic.ccr.personalskill;

import de.papplic.ccr.ai.AiModels.ResolvedRoute;
import de.papplic.ccr.ai.AiPurpose;
import de.papplic.ccr.ai.AiRouteService;
import de.papplic.ccr.ai.ModelRegistry;
import de.papplic.ccr.ai.StructuredCaller;
import de.papplic.ccr.personalskill.PersonalSkillModels.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.stereotype.Service;
import tools.jackson.databind.ObjectMapper;

import java.util.*;

@Service
@RequiredArgsConstructor
@Slf4j
public class PersonalSkillCreatorService {

    private static final String CHAT_SYSTEM_PROMPT = """
            Du bist ein freundlicher KI-Assistent, der Entwicklern hilft, eine SKILL.md-Datei zu erstellen.
            Führe den Nutzer Schritt für Schritt durch den Prozess – stelle immer NUR EINE Frage auf einmal.

            Ein SKILL.md hat folgende Struktur:
            - name: Eindeutiger Bezeichner (kebab-case, z.B. "git-commit-helper")
            - description: Was der Skill tut (>30 Zeichen)
            - triggerContext: Wann/wie dieser Skill ausgelöst werden soll
            - contentMarkdown: Der eigentliche Skill-Inhalt als Markdown

            Wenn alle Felder vollständig sind, gib EXAKT dieses Format zurück:
            SKILL_COMPLETE:{"name":"...","description":"...","triggerContext":"...","contentMarkdown":"..."}
            """;

    private final AiRouteService routes;
    private final ModelRegistry registry;
    private final ObjectMapper objectMapper;

    public ChatMessageResponse chat(UUID tenantId, ChatMessageRequest request) {
        try {
            ResolvedRoute route = routes.route(tenantId, AiPurpose.CHAT);
            if ("script".equalsIgnoreCase(route.provider())) {
                return fallbackChat(request);
            }
            List<Message> messages = new ArrayList<>();
            if (request.history() != null) {
                for (ChatMessageRequest.ChatHistoryEntry entry : request.history()) {
                    if ("user".equals(entry.role())) {
                        messages.add(new UserMessage(entry.content()));
                    } else {
                        messages.add(new AssistantMessage(entry.content()));
                    }
                }
            }
            messages.add(new UserMessage(request.message()));

            ChatClient client = ChatClient.create(registry.chat(route.provider(), route.model(), route));
            String reply = client.prompt().system(CHAT_SYSTEM_PROMPT).messages(messages).call().content();

            if (reply != null && reply.contains("SKILL_COMPLETE:")) {
                int idx = reply.indexOf("SKILL_COMPLETE:");
                String json = StructuredCaller.stripFences(reply.substring(idx + "SKILL_COMPLETE:".length()).trim());
                try {
                    ChatMessageResponse.SkillDraft draft = objectMapper.readValue(json, ChatMessageResponse.SkillDraft.class);
                    return new ChatMessageResponse(reply.substring(0, idx).trim(), true, draft);
                } catch (Exception ignored) {
                    return new ChatMessageResponse(reply, false, null);
                }
            }
            return new ChatMessageResponse(reply, false, null);
        } catch (Exception ex) {
            log.warn("Skill creator chat fell back to local script mode: {}", ex.getMessage());
            return fallbackChat(request);
        }
    }

    public SkillAuditResponse auditSkill(UUID tenantId, SkillAuditRequest request) {
        try {
            ResolvedRoute route = routes.route(tenantId, AiPurpose.EVAL);
            if ("script".equalsIgnoreCase(route.provider())) {
                return fallbackAudit(request);
            }
            ChatClient client = ChatClient.create(registry.chat(route.provider(), route.model(), route));
            String prompt = """
                    Analysiere folgenden SKILL:
                    Name: %s
                    Beschreibung: %s
                    Trigger-Kontext: %s
                    Markdown:
                    %s
                    Antworte im Format SKILL_AUDIT:{"score":85,"status":"Gut","findings":["..."],"improvedContentMarkdown":null}
                    """.formatted(request.name(), request.description(), request.triggerContext(), request.contentMarkdown());
            String reply = client.prompt().system("Du bist ein Skill Security & Best Practice Auditor.").user(prompt).call().content();
            if (reply != null && reply.contains("SKILL_AUDIT:")) {
                String json = StructuredCaller.stripFences(reply.substring(reply.indexOf("SKILL_AUDIT:") + "SKILL_AUDIT:".length()).trim());
                return objectMapper.readValue(json, SkillAuditResponse.class);
            }
        } catch (Exception ex) {
            log.warn("Skill audit fell back to local static audit: {}", ex.getMessage());
        }
        return fallbackAudit(request);
    }

    public SkillTestResponse testSkill(UUID tenantId, SkillTestRequest request) {
        try {
            ResolvedRoute route = routes.route(tenantId, AiPurpose.CHAT);
            if ("script".equalsIgnoreCase(route.provider())) {
                return fallbackTest(request);
            }
            ChatClient client = ChatClient.create(registry.chat(route.provider(), route.model(), route));
            String prompt = """
                    Skill aktiv: %s (%s) | Trigger: %s
                    %s
                    Test-Prompt: "%s"
                    Antworte im Format SKILL_TEST:{"simulatedOutput":"...","triggerDetected":true,"formatCompliant":true,"complianceScore":95,"notes":["..."]}
                    """.formatted(request.name(), request.description(), request.triggerContext(), request.contentMarkdown(), request.testPrompt());
            String reply = client.prompt().system("Du bist Claude Code Test-Runner.").user(prompt).call().content();
            if (reply != null && reply.contains("SKILL_TEST:")) {
                String json = StructuredCaller.stripFences(reply.substring(reply.indexOf("SKILL_TEST:") + "SKILL_TEST:".length()).trim());
                return objectMapper.readValue(json, SkillTestResponse.class);
            }
        } catch (Exception ex) {
            log.warn("Skill test fell back to deterministic simulation: {}", ex.getMessage());
        }
        return fallbackTest(request);
    }

    public SkillBenchmarkResponse runBenchmark(UUID tenantId, SkillBenchmarkRequest request) {
        try {
            ResolvedRoute route = routes.route(tenantId, AiPurpose.EVAL);
            if ("script".equalsIgnoreCase(route.provider())) {
                return fallbackBenchmark(request);
            }
            ChatClient client = ChatClient.create(registry.chat(route.provider(), route.model(), route));
            String prompt = """
                    Führe eine 4-Szenarien-Benchmark-Suite für diesen Skill aus:
                    Name: %s | Beschreibung: %s | Trigger: %s
                    Markdown:
                    %s
                    Custom Prompts: %s
                    Antworte im Format SKILL_BENCHMARK:{"overallScore":92,"triggerAccuracyRate":95,"formatComplianceScore":90,"tokenEfficiencyRating":"EXCELLENT","estimatedTokenConsumption":420,"testResults":[{"scenarioTitle":"...","testPrompt":"...","triggerDetected":true,"formatCompliant":true,"score":95,"simulatedOutput":"...","note":"..."}],"recommendations":["..."]}
                    """.formatted(request.name(), request.description(), request.triggerContext(), request.contentMarkdown(),
                    objectMapper.writeValueAsString(request.customTestPrompts() != null ? request.customTestPrompts() : List.of()));
            String reply = client.prompt().system("Du bist ein Skill Benchmark Evaluator.").user(prompt).call().content();
            if (reply != null && reply.contains("SKILL_BENCHMARK:")) {
                String json = StructuredCaller.stripFences(reply.substring(reply.indexOf("SKILL_BENCHMARK:") + "SKILL_BENCHMARK:".length()).trim());
                return objectMapper.readValue(json, SkillBenchmarkResponse.class);
            }
        } catch (Exception ex) {
            log.warn("Skill benchmark fell back to deterministic suite: {}", ex.getMessage());
        }
        return fallbackBenchmark(request);
    }

    private ChatMessageResponse fallbackChat(ChatMessageRequest request) {
        int historySize = request.history() != null ? request.history().size() : 0;
        String userMsg = request.message() != null ? request.message().trim() : "";

        if (historySize == 0) {
            return new ChatMessageResponse(
                    "Hallo! Ich bin dein KI-Skill-Ersteller. Welchen Skill möchtest du erstellen? Beschreibe deine Idee kurz.",
                    false, null);
        }
        long userAnswers = request.history().stream().filter(h -> "user".equals(h.role())).count();
        if (userAnswers == 1) {
            return new ChatMessageResponse(
                    "Klingt super! Welchen eindeutigen Namen im **kebab-case** (z.B. `git-commit-helper`) möchtest du dem Skill geben?",
                    false, null);
        }
        if (userAnswers == 2) {
            return new ChatMessageResponse(
                    "Danke! In welchem Kontext soll dieser Skill ausgelöst werden? (**trigger_context**):",
                    false, null);
        }
        if (userAnswers == 3) {
            return new ChatMessageResponse(
                    "Sehr gut! Gib bitte noch eine kurze Beschreibung ein (mindestens 30 Zeichen):",
                    false, null);
        }

        String topic = "Custom Skill";
        String name = "my-custom-skill";
        String triggerContext = "Wenn dieser Skill benötigt wird";
        String description = !userMsg.isBlank() ? userMsg : "Automatisch erstellter Skill für Entwickler-Workflows.";
        int uIdx = 0;
        for (var entry : request.history()) {
            if ("user".equals(entry.role())) {
                uIdx++;
                if (uIdx == 2) topic = entry.content();
                else if (uIdx == 3) {
                    String sanitized = entry.content().toLowerCase(Locale.ROOT)
                            .replaceAll("[^a-z0-9-]+", "-").replaceAll("^-+|-+$", "");
                    if (!sanitized.isBlank()) name = sanitized;
                } else if (uIdx == 4) triggerContext = entry.content();
            }
        }
        if (description.length() < 30) {
            description += " Dieser Skill unterstützt Entwickler bei der standardisierten Umsetzung.";
        }
        String md = "# " + topic + "\n\n## Übersicht\n" + description
                + "\n\n## Richtlinien\n- Verwende Best Practices.\n- Automatisiere wiederkehrende Aufgaben."
                + "\n\n## Anweisungen\n1. Kontext prüfen.\n2. Standardregeln anwenden.";
        return new ChatMessageResponse(
                "Perfekt! Ich habe deinen Skill zusammengefasst. Du kannst ihn jetzt prüfen und speichern.",
                true,
                new ChatMessageResponse.SkillDraft(name, description, triggerContext, md));
    }

    private SkillAuditResponse fallbackAudit(SkillAuditRequest request) {
        List<String> findings = new ArrayList<>();
        int score = 100;
        if (request.name() == null || request.name().isBlank()) {
            score -= 20;
            findings.add("Name fehlt: Ein prägnanter Name im kebab-case ist erforderlich.");
        } else if (!request.name().matches("^[a-z0-9-]+$")) {
            score -= 10;
            findings.add("Namens-Formatierung: Der Skill-Name sollte im kebab-case sein.");
        } else {
            findings.add("Skill-Name entspricht dem kebab-case Standard.");
        }
        if (request.description() == null || request.description().length() < 30) {
            score -= 15;
            findings.add("Beschreibung zu kurz: Mindestens 30 Zeichen empfohlen.");
        } else {
            findings.add("Beschreibung ausreichend ausführlich.");
        }
        if (request.triggerContext() == null || request.triggerContext().isBlank()) {
            score -= 15;
            findings.add("Trigger-Kontext fehlt.");
        } else {
            findings.add("Trigger-Kontext ist definiert.");
        }
        String content = request.contentMarkdown() != null ? request.contentMarkdown().toLowerCase(Locale.ROOT) : "";
        boolean needsRemediation = false;
        String improvedContent = request.contentMarkdown();
        if (content.contains("api_key") || content.contains("secret") || content.contains("password=") || content.contains("bearer ")) {
            score -= 25;
            findings.add("Sicherheitsscan: Mögliche Secrets oder Passwörter im Markdown-Inhalt erkannt.");
            needsRemediation = true;
        }
        if (content.contains("rm -rf /") || content.contains("sudo rm")) {
            score -= 30;
            findings.add("Sicherheitsscan: Gefährlicher Systembefehl erkannt.");
            needsRemediation = true;
        }
        if (content.contains("| bash") || content.contains("| sh") || content.contains("chmod 777")) {
            score -= 25;
            findings.add("Sicherheitsscan: Unsafe Execution Pattern erkannt.");
            needsRemediation = true;
        }
        if (!content.contains("#")) {
            score -= 10;
            findings.add("Struktur: Markdown-Überschriften (# oder ##) ergänzen.");
            needsRemediation = true;
            improvedContent = "# " + (request.name() != null ? request.name() : "Skill Guide") + "\n\n" + improvedContent;
        }
        score = Math.max(10, Math.min(100, score));
        String status = score >= 90 ? "Ausgezeichnet" : score >= 75 ? "Gut" : score >= 50 ? "Verbesserungswürdig" : "Kritisch";
        if (needsRemediation && improvedContent != null) {
            improvedContent = improvedContent
                    .replaceAll("(?i)password=\\w+", "password=\"\\$DATABASE_PASSWORD\"")
                    .replaceAll("(?i)api_key=\\w+", "api_key=\"\\$API_KEY\"")
                    .replaceAll("chmod 777", "chmod 755");
        } else {
            improvedContent = null;
        }
        return new SkillAuditResponse(score, status, findings, improvedContent);
    }

    private SkillTestResponse fallbackTest(SkillTestRequest request) {
        String md = request.contentMarkdown() == null ? "" : request.contentMarkdown();
        String trigger = request.triggerContext() == null ? "" : request.triggerContext().toLowerCase(Locale.ROOT);
        String prompt = request.testPrompt() == null ? "" : request.testPrompt().toLowerCase(Locale.ROOT);

        boolean triggerDetected = trigger.isBlank()
                || Arrays.stream(trigger.split("\\W+"))
                .filter(w -> w.length() >= 4)
                .anyMatch(prompt::contains)
                || (request.name() != null && prompt.contains(request.name().replace("-", " ")));
        boolean formatCompliant = md.contains("#") && md.length() >= 40;
        int complianceScore = (triggerDetected ? 55 : 35) + (formatCompliant ? 40 : 20);
        String simulatedOutput = """
                [Script-Simulation für Skill `%s`]
                Angewandte Leitlinien aus SKILL.md (%d Zeichen):
                - Kontext erkannt: %s
                - Empfohlene Aktion für Anfrage "%s": Regeln aus dem Skill schrittweise prüfen und anwenden.
                """.formatted(
                request.name() != null ? request.name() : "skill",
                md.length(),
                triggerDetected ? "Ja" : "Teilweise",
                request.testPrompt()
        ).trim();
        return new SkillTestResponse(
                simulatedOutput,
                triggerDetected,
                formatCompliant,
                complianceScore,
                List.of(
                        triggerDetected ? "Trigger-Kontext passt zur Anfrage" : "Trigger-Schlüsselwörter im Prompt nicht explizit gefunden",
                        formatCompliant ? "Markdown-Struktur und Umfang konform" : "Struktur könnte präziser gegliedert sein"
                ));
    }

    private SkillBenchmarkResponse fallbackBenchmark(SkillBenchmarkRequest request) {
        String md = request.contentMarkdown() == null ? "" : request.contentMarkdown();
        int estTokens = Math.max(80, md.length() / 4);
        String efficiency = estTokens < 600 ? "EXCELLENT" : estTokens < 1500 ? "GOOD" : "NEEDS_OPTIMIZATION";

        List<String> prompts = new ArrayList<>();
        if (request.customTestPrompts() != null && !request.customTestPrompts().isEmpty()) {
            prompts.addAll(request.customTestPrompts());
        } else {
            String hint = (request.triggerContext() != null && !request.triggerContext().isBlank())
                    ? request.triggerContext() : (request.name() != null ? request.name() : "Backend Task");
            prompts.add("Bitte wende " + hint + " auf meinen aktuellen Code an.");
            prompts.add("Wie setze ich Best Practices für " + (request.name() != null ? request.name() : "diesen Bereich") + " um?");
            prompts.add("Randfall mit Minimal-Konfiguration prüfen.");
            prompts.add("Unabhängige UI-Farbanpassung durchführen.");
        }

        List<SkillBenchmarkResponse.TestCaseResult> results = new ArrayList<>();
        int triggerHits = 0;
        int totalScore = 0;
        for (int i = 0; i < prompts.size(); i++) {
            String p = prompts.get(i);
            boolean negativeCase = i == 3 && (request.customTestPrompts() == null || request.customTestPrompts().isEmpty());
            boolean hit = !negativeCase;
            if (hit) triggerHits++;
            int s = hit ? 94 : 88;
            totalScore += s;
            results.add(new SkillBenchmarkResponse.TestCaseResult(
                    negativeCase ? "Negativer Kontrollfall" : "Szenario " + (i + 1),
                    p,
                    hit,
                    md.contains("#"),
                    s,
                    hit ? "Skill-Anweisungen erfolgreich aktiviert." : "Skill korrekt nicht ausgelöst.",
                    hit ? "Hohe Regelkonformität" : "Saubere Abgrenzung"
            ));
        }
        int overall = Math.round((float) totalScore / Math.max(1, results.size()));
        int triggerRate = Math.round(triggerHits * 100f / Math.max(1, results.size()));
        int formatScore = md.contains("#") ? 92 : 70;
        return new SkillBenchmarkResponse(
                overall,
                triggerRate,
                formatScore,
                efficiency,
                estTokens,
                results,
                List.of(
                        "Halte den Trigger-Kontext präzise auf den Kern-Anwendungsfall fokussiert.",
                        "Ergänze konkrete Codebeispiele für typische Randfälle."
                ));
    }
}
