package de.papplic.ccr.governance;

import org.yaml.snakeyaml.Yaml;

import java.util.Collections;
import java.util.Map;

/** Lenient YAML frontmatter reader for {@code SKILL.md}: an empty map when absent or unreadable. */
final class SkillFrontmatter {

    private SkillFrontmatter() {}

    @SuppressWarnings("unchecked")
    static Map<String, Object> parse(String content) {
        if (content == null || !content.stripLeading().startsWith("---")) return Collections.emptyMap();
        String[] lines = content.split("\\r?\\n", -1);
        int closing = -1;
        for (int i = 1; i < lines.length; i++) {
            if (lines[i].trim().equals("---")) {
                closing = i;
                break;
            }
        }
        if (closing == -1) return Collections.emptyMap();
        StringBuilder yamlText = new StringBuilder();
        for (int i = 1; i < closing; i++) yamlText.append(lines[i]).append("\n");
        try {
            Object parsed = new Yaml().load(yamlText.toString());
            if (parsed instanceof Map<?, ?> map) return (Map<String, Object>) map;
        } catch (Exception ignored) {}
        return Collections.emptyMap();
    }
}
