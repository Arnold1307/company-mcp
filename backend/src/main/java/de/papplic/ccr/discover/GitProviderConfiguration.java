package de.papplic.ccr.discover;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "git")
public record GitProviderConfiguration(String baseUrl, String personalToken) {}
