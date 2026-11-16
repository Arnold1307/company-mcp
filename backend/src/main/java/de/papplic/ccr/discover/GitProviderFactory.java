package de.papplic.ccr.discover;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.ObjectMapper;

@Configuration
public class GitProviderFactory {

    @Bean
    public GitProviderService gitProviderService(GitProviderConfiguration config, ObjectMapper objectMapper) {
        String baseUrl = (config.baseUrl() != null && !config.baseUrl().isBlank())
                ? config.baseUrl() : "https://api.github.com";
        String token = config.personalToken();
        if (baseUrl.contains("api.github.com")) {
            return new GitHubProviderService(baseUrl, token, objectMapper);
        }
        return new GitLabProviderService(baseUrl, token, objectMapper);
    }
}
