package de.papplic.ccr.governance;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

@ConfigurationProperties(prefix = "kanon.gitlab")
public record GitLabProperties(
        boolean enabled,
        String baseUrl,
        String token,
        String group,
        String targetBranch,
        Duration connectTimeout,
        Duration requestTimeout,
        Duration pollInterval,
        Duration pollInitialDelay,
        Simulate simulate
) {
    public GitLabProperties {
        if (baseUrl == null || baseUrl.isBlank()) baseUrl = "https://gitlab.com";
        if (group == null || group.isBlank()) group = "kanon";
        if (targetBranch == null || targetBranch.isBlank()) targetBranch = "main";
        if (connectTimeout == null) connectTimeout = Duration.ofSeconds(5);
        if (requestTimeout == null) requestTimeout = Duration.ofSeconds(10);
        if (pollInterval == null) pollInterval = Duration.ofMinutes(5);
        if (pollInitialDelay == null) pollInitialDelay = Duration.ofMinutes(1);
        if (simulate == null) simulate = new Simulate(Duration.ofMinutes(2));
    }

    public record Simulate(Duration mergeAfter) {
        public Simulate {
            if (mergeAfter == null) mergeAfter = Duration.ofMinutes(2);
        }
    }
}
