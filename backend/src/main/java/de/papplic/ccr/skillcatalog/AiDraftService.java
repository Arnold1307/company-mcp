package de.papplic.ccr.skillcatalog;

import de.papplic.ccr.ai.AiModels.ResolvedRoute;
import de.papplic.ccr.ai.AiPurpose;
import de.papplic.ccr.ai.AiRouteService;
import de.papplic.ccr.ai.ModelRegistry;
import de.papplic.ccr.ai.StructuredCaller;
import de.papplic.ccr.skillcatalog.SkillCatalogModels.SkillDraftFileResponse;
import de.papplic.ccr.skillcatalog.SkillCatalogModels.SkillDraftRequest;
import de.papplic.ccr.skillcatalog.SkillCatalogModels.SkillDraftResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.stereotype.Service;
import tools.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Slf4j
public class AiDraftService {

    private final AiRouteService routes;
    private final ModelRegistry registry;
    private final ObjectMapper objectMapper;

    public SkillDraftResponse generateDraft(UUID tenantId, SkillDraftRequest request) {
        try {
            ResolvedRoute route = routes.route(tenantId, AiPurpose.DRAFT);
            if ("script".equalsIgnoreCase(route.provider())) {
                return generateLocalFallbackDraft(request);
            }
            ChatClient client = ChatClient.create(registry.chat(route.provider(), route.model(), route));
            String reply = client.prompt()
                    .system(getSystemPrompt(request.formatStyle())
                            + "\nAntworte als reines JSON: {\"title\":\"...\",\"description\":\"...\",\"contentMarkdown\":\"...\",\"files\":[{\"fileName\":\"...\",\"fileDescription\":\"...\",\"fileContent\":\"...\"}]}")
                    .user(buildUserMessage(request))
                    .call()
                    .content();
            return objectMapper.readValue(StructuredCaller.stripFences(reply), SkillDraftResponse.class);
        } catch (Exception ex) {
            log.warn("AI draft generation fell back to local drafting: {}", ex.getMessage());
            return generateLocalFallbackDraft(request);
        }
    }

    private static String getSystemPrompt(String style) {
        String formatInstruction = switch (style != null ? style.toUpperCase() : "TUTORIAL") {
            case "FAQ" -> "Format the Markdown body strictly in FAQ format (## Q: ... / A: ...).";
            case "REFERENCE" -> "Format the Markdown body strictly as a Reference Cheatsheet with tables and code snippets.";
            case "BEST_PRACTICES" -> "Format the Markdown body strictly as a Security & Architecture Best Practices Guide.";
            default -> "Format the Markdown body strictly as a Step-by-Step Tutorial with clear steps and code samples.";
        };
        return "You are an expert technical writer turning developer notes into a structured SKILL.md bundle.\n" + formatInstruction;
    }

    private static String buildUserMessage(SkillDraftRequest request) {
        StringBuilder sb = new StringBuilder();
        if (request.titleHint() != null && !request.titleHint().isBlank()) {
            sb.append("Working title hint: ").append(request.titleHint()).append("\n\n");
        }
        sb.append("Raw notes:\n").append(request.rawNotes());
        return sb.toString();
    }

    private static SkillDraftResponse generateLocalFallbackDraft(SkillDraftRequest request) {
        String title = request.titleHint() != null && !request.titleHint().isBlank()
                ? request.titleHint().trim()
                : "Skill Guide";
        String description = "Praxisleitfaden auf Basis strukturierter Entwicklernotizen.";
        String[] lines = request.rawNotes() != null ? request.rawNotes().split("\n") : new String[0];
        StringBuilder markdown = new StringBuilder();
        String style = request.formatStyle() != null ? request.formatStyle().toUpperCase() : "TUTORIAL";
        List<SkillDraftFileResponse> files = new ArrayList<>();

        markdown.append("# ").append(title).append("\n\n## Überblick & Kontext\n")
                .append("Strukturierter Leitfaden nach Best Practices.\n\n");

        if ("FAQ".equals(style)) {
            markdown.append("## Häufige Fragen (FAQ)\n\n");
            for (String line : lines) {
                if (line.isBlank()) continue;
                markdown.append("### Q: Wie wird '").append(line.trim()).append("' umgesetzt?\n")
                        .append("A: Konfiguriere den Bereich gemäß Standardvorgaben und prüfe ihn über automatisierte Checks.\n\n");
            }
            files.add(new SkillDraftFileResponse("faq-notes.txt", "Ursprüngliche Entwicklernotizen", request.rawNotes()));
        } else if ("REFERENCE".equals(style)) {
            markdown.append("## Referenz-Tabelle\n\n| Thema | Status | Hinweis |\n| --- | --- | --- |\n");
            for (String line : lines) {
                if (line.isBlank()) continue;
                markdown.append("| `").append(line.trim()).append("` | AKTIV | Standardkonfiguration anwenden. |\n");
            }
            markdown.append("\n");
            files.add(new SkillDraftFileResponse("config-template.json", "Konfigurationsvorlage", "{\n  \"enabled\": true\n}\n"));
        } else if ("BEST_PRACTICES".equals(style)) {
            markdown.append("## Security & Best-Practices-Checkliste\n\n");
            for (String line : lines) {
                if (line.isBlank()) continue;
                markdown.append("- **").append(line.trim()).append("**: Eingaben validieren und Least-Privilege durchsetzen.\n");
            }
            markdown.append("\n");
            files.add(new SkillDraftFileResponse("audit-checklist.md", "Prüfliste", "# Checkliste\n- [ ] Berechtigungen geprüft\n"));
        } else {
            markdown.append("## Schritt-für-Schritt-Vorgehen\n\n");
            int step = 1;
            for (String line : lines) {
                if (line.isBlank()) continue;
                markdown.append("### Schritt ").append(step++).append(": ").append(line.trim()).append("\n")
                        .append("Umsetzung prüfen, testen und Änderungen sauber dokumentieren.\n\n");
            }
            if (step == 1) {
                markdown.append("### Schritt 1: Grundlagen einrichten\nKontext klären und Richtlinien anwenden.\n\n");
            }
            files.add(new SkillDraftFileResponse("setup-helper.sh", "Hilfsskript", "#!/bin/bash\nset -euo pipefail\necho \"Skill Setup OK\"\n"));
        }

        return new SkillDraftResponse(title, description, markdown.toString(), files);
    }
}
