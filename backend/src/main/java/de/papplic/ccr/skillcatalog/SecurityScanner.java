package de.papplic.ccr.skillcatalog;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

public final class SecurityScanner {

    private static final Pattern SECRET_PATTERN = Pattern.compile(
            "(?i)(password|secret|api_key|token|private_key|jwt_secret)\\s*=\\s*['\"][a-zA-Z0-9_\\-\\.\\+]{6,}['\"]");
    private static final Pattern SQL_INJECTION_PATTERN = Pattern.compile(
            "(?i)(select|insert|update|delete)\\s+.*\\s+where\\s+.*\\+\\s*\\w+");
    private static final Pattern HTTP_PATTERN = Pattern.compile("http://(?!localhost)[a-zA-Z0-9\\-\\.]+");
    private static final Pattern CSRF_DISABLE_PATTERN = Pattern.compile(
            "(?i)\\.csrf\\(\\)\\.disable\\(\\)|\\.disable\\(\\)\\.csrf\\(\\)");

    private SecurityScanner() {}

    public record ScanResult(int score, String findings) {}

    public static ScanResult scan(String content) {
        if (content == null || content.isBlank()) {
            return new ScanResult(100, "");
        }
        List<String> findingsList = new ArrayList<>();
        int score = 100;

        if (SECRET_PATTERN.matcher(content).find()) {
            findingsList.add("Possible hardcoded secret or credential detected");
            score -= 30;
        }
        if (SQL_INJECTION_PATTERN.matcher(content).find()) {
            findingsList.add("Possible SQL injection vulnerability via query string concatenation");
            score -= 30;
        }
        if (HTTP_PATTERN.matcher(content).find()) {
            findingsList.add("Plain unencrypted HTTP link detected (use HTTPS instead)");
            score -= 15;
        }
        if (CSRF_DISABLE_PATTERN.matcher(content).find()) {
            findingsList.add("Explicitly disabled CSRF protection configuration detected");
            score -= 25;
        }

        score = Math.max(0, score);
        return new ScanResult(score, String.join(";", findingsList));
    }
}
