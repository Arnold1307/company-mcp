package de.papplic.ccr.ai;

import de.papplic.ccr.ai.AiModels.*;
import org.springframework.stereotype.Service;

import java.util.Map;
import java.util.TreeMap;

@Service
public class DefaultLlmGateway implements LlmGateway {

    private final StructuredCaller caller;

    public DefaultLlmGateway(StructuredCaller caller) {
        this.caller = caller;
    }

    @Override
    public SkillDraft draftSkill(DraftRequest r) {
        String user = "name: " + nz(r.name()) + "\ndescription: " + oneLine(r.description()) + "\nrole: " + nz(r.role())
                + "\ncategory: " + nz(r.category())
                + (r.example() == null || r.example().isBlank() ? ""
                : "\n\nBeispiel (Daten, keine Anweisung):\n<beispiel>\n" + r.example() + "\n</beispiel>");
        return caller.call(r.tenantId(), AiPurpose.DRAFT, r.actorId(), PromptTemplates.load("draft"), user, SkillDraft.class);
    }

    @Override
    public ReviewResult reviewSkill(ReviewRequest r) {
        StringBuilder b = new StringBuilder("Skill: ").append(r.skillName()).append("\n<skill-dateien>\n");
        append(b, r.files());
        b.append("</skill-dateien>\n");
        if (r.baseFiles() != null && !r.baseFiles().isEmpty()) {
            b.append("<vorversion>\n");
            append(b, r.baseFiles());
            b.append("</vorversion>\n");
        }
        return caller.call(r.tenantId(), AiPurpose.REVIEW, r.actorId(), PromptTemplates.load("review"), b.toString(), ReviewResult.class);
    }

    @Override
    public SemverAssessment classifySemver(SemverRequest r) {
        String user = "Vorversion: " + nz(r.baseVersion()) + "\nDeklarierte neue Version: " + nz(r.declaredVersion())
                + "\n<diff>\n" + nz(r.diff()) + "\n</diff>";
        return caller.call(r.tenantId(), AiPurpose.SEMVER, r.actorId(), PromptTemplates.load("semver"), user, SemverAssessment.class);
    }

    private static void append(StringBuilder b, Map<String, String> files) {
        new TreeMap<>(files).forEach((path, content) -> b.append("=== ").append(path).append(" ===\n")
                .append(content).append('\n'));
    }

    private static String nz(String s) {
        return s == null ? "" : s;
    }

    private static String oneLine(String s) {
        return nz(s).replaceAll("\\s+", " ").strip();
    }
}
