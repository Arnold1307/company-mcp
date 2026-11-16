package de.papplic.ccr.skillcatalog;

import de.papplic.ccr.common.BadInputException;
import org.springframework.stereotype.Service;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

@Service
public class SkillBundleService {

    private static final Set<String> FORBIDDEN_WINDOWS_NAMES = Set.of(
            "CON", "PRN", "AUX", "NUL",
            "COM1", "COM2", "COM3", "COM4", "COM5", "COM6", "COM7", "COM8", "COM9",
            "LPT1", "LPT2", "LPT3", "LPT4", "LPT5", "LPT6", "LPT7", "LPT8", "LPT9"
    );

    public record SkillBundle(Map<String, String> files) {}

    public String formatSkillMd(String slug, String description, String contentMarkdown) {
        String normalized = contentMarkdown != null ? contentMarkdown.replace("\r\n", "\n").replace("\r", "\n") : "";
        String desc = description != null ? description.trim() : "";
        String safeDesc = desc.replace("\\", "\\\\").replace("\"", "\\\"");

        if (normalized.startsWith("---")) {
            int secondDelim = normalized.indexOf("\n---", 3);
            if (secondDelim != -1) {
                String frontmatter = normalized.substring(3, secondDelim);
                String body = normalized.substring(secondDelim + 4);
                if (body.startsWith("\n")) body = body.substring(1);

                List<String> lines = new ArrayList<>(Arrays.asList(frontmatter.split("\n")));
                boolean hasName = false;
                boolean hasDesc = false;
                for (int i = 0; i < lines.size(); i++) {
                    String trimmed = lines.get(i).trim();
                    if (trimmed.startsWith("name:")) {
                        hasName = true;
                        lines.set(i, "name: " + slug);
                    } else if (trimmed.startsWith("description:")) {
                        hasDesc = true;
                        if (trimmed.equals("description:") || trimmed.equals("description: \"\"")) {
                            lines.set(i, "description: \"" + safeDesc + "\"");
                        }
                    }
                }
                if (!hasName) lines.add(0, "name: " + slug);
                if (!hasDesc) lines.add(1, "description: \"" + safeDesc + "\"");

                StringBuilder sb = new StringBuilder("---\n");
                for (String line : lines) {
                    if (!line.isBlank()) sb.append(line).append("\n");
                }
                sb.append("---\n\n").append(body.trim()).append("\n");
                return sb.toString();
            }
        }

        return "---\nname: " + slug + "\ndescription: \"" + safeDesc + "\"\n---\n\n" + normalized.trim() + "\n";
    }

    public void validateFileName(String fileName) {
        if (fileName == null || fileName.isBlank()) {
            throw new BadInputException("File name must not be blank");
        }
        if (fileName.equalsIgnoreCase("SKILL.md")) {
            throw new BadInputException("Companion file cannot be named SKILL.md");
        }
        if (fileName.contains("/") || fileName.contains("\\") || fileName.contains("..")) {
            throw new BadInputException("Invalid file name (path traversal): " + fileName);
        }
        String baseName = fileName.contains(".") ? fileName.substring(0, fileName.lastIndexOf('.')) : fileName;
        if (FORBIDDEN_WINDOWS_NAMES.contains(baseName.toUpperCase(Locale.ROOT)) || fileName.endsWith(".")) {
            throw new BadInputException("Invalid file name (reserved system name): " + fileName);
        }
    }

    public SkillBundle createBundle(String slug, String description, String contentMarkdown, Map<String, String> companionFiles) {
        Map<String, String> files = new LinkedHashMap<>();
        files.put("SKILL.md", formatSkillMd(slug, description, contentMarkdown));

        if (companionFiles != null) {
            Set<String> seenLower = new HashSet<>();
            seenLower.add("skill.md");
            for (Map.Entry<String, String> entry : companionFiles.entrySet()) {
                String name = entry.getKey();
                if ("SKILL.md".equalsIgnoreCase(name)) continue;
                String lower = name.toLowerCase(Locale.ROOT);
                if (seenLower.contains(lower)) {
                    throw new BadInputException("Duplicate companion file name: " + name);
                }
                seenLower.add(lower);
                files.put(name, entry.getValue() != null ? entry.getValue() : "");
            }
        }
        return new SkillBundle(files);
    }

    public byte[] createZip(SkillBundle bundle) {
        try (ByteArrayOutputStream baos = new ByteArrayOutputStream();
             ZipOutputStream zos = new ZipOutputStream(baos)) {
            List<String> sortedNames = new ArrayList<>(bundle.files().keySet());
            Collections.sort(sortedNames);
            for (String fileName : sortedNames) {
                String content = bundle.files().get(fileName);
                zos.putNextEntry(new ZipEntry(fileName));
                zos.write((content == null ? "" : content).getBytes(StandardCharsets.UTF_8));
                zos.closeEntry();
            }
            zos.finish();
            return baos.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException("Failed to generate ZIP archive from bundle", e);
        }
    }
}
