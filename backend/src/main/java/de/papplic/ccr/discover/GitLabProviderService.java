package de.papplic.ccr.discover;

import de.papplic.ccr.common.BadInputException;
import de.papplic.ccr.common.GitProviderException;
import de.papplic.ccr.common.NotFoundException;
import de.papplic.ccr.common.RuleViolationException;
import org.springframework.http.ResponseEntity;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.util.UriUtils;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

public class GitLabProviderService implements GitProviderService {

    private static final int PAGE_SIZE = 100;
    private static final int MAX_PAGES = 50;

    private final String baseUrl;
    private final RestClient restClient;
    private final ObjectMapper objectMapper;

    public GitLabProviderService(String baseUrl, String token, ObjectMapper objectMapper) {
        this(RestClient.builder(), baseUrl, token, objectMapper);
    }

    GitLabProviderService(RestClient.Builder builder, String baseUrl, String token, ObjectMapper objectMapper) {
        this.baseUrl = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        if (token != null && !token.isBlank()) {
            builder.defaultHeader("PRIVATE-TOKEN", token);
        }
        this.restClient = builder.build();
        this.objectMapper = objectMapper;
    }

    @Override
    public List<RemoteSkillFile> listSkillFiles(String fullName) {
        RepoPathValidator.requireSafeFullName(fullName);
        try {
            String project = UriUtils.encodePathSegment(fullName, StandardCharsets.UTF_8);
            List<RemoteSkillFile> result = new ArrayList<>();
            String nextPage;
            int page = 1;
            do {
                ResponseEntity<String> response = restClient.get()
                        .uri(URI.create(baseUrl + "/api/v4/projects/" + project
                                + "/repository/tree?recursive=true&ref=HEAD&per_page=" + PAGE_SIZE + "&page=" + page))
                        .retrieve()
                        .toEntity(String.class);
                JsonNode root = objectMapper.readTree(response.getBody());
                for (JsonNode node : root) {
                    String type = node.path("type").asText();
                    String path = node.path("path").asText();
                    if ("blob".equals(type) && path.endsWith(".md")) {
                        String name = node.path("name").asText();
                        result.add(new RemoteSkillFile(path, name));
                    }
                }
                nextPage = response.getHeaders().getFirst("X-Next-Page");
                page++;
                if (page > MAX_PAGES && nextPage != null && !nextPage.isBlank()) {
                    throw new RuleViolationException(
                            "Das Repository ist zu groß, um alle Skills aufzulisten. Bitte Skills einzeln per Pfad importieren.");
                }
            } while (nextPage != null && !nextPage.isBlank());
            return result;
        } catch (BadInputException | NotFoundException | RuleViolationException | GitProviderException e) {
            throw e;
        } catch (HttpClientErrorException.NotFound e) {
            throw new NotFoundException("Repository not found or inaccessible: " + fullName);
        } catch (HttpClientErrorException e) {
            throw new GitProviderException("GitLab API error: " + e.getMessage());
        } catch (RestClientException e) {
            throw new GitProviderException("Git provider unreachable: " + e.getMessage(), e);
        } catch (Exception e) {
            throw new GitProviderException("Failed to list files: " + e.getMessage(), e);
        }
    }

    @Override
    public String fetchFileContent(String fullName, String path) {
        RepoPathValidator.requireSafeFullName(fullName);
        RepoPathValidator.requireSafeRepoPath(path);
        try {
            String project = UriUtils.encodePathSegment(fullName, StandardCharsets.UTF_8);
            String filePath = UriUtils.encodePathSegment(path, StandardCharsets.UTF_8);
            return restClient.get()
                    .uri(URI.create(baseUrl + "/api/v4/projects/" + project
                            + "/repository/files/" + filePath + "/raw?ref=HEAD"))
                    .retrieve()
                    .body(String.class);
        } catch (BadInputException | NotFoundException | RuleViolationException | GitProviderException e) {
            throw e;
        } catch (HttpClientErrorException.NotFound e) {
            throw new NotFoundException("File not found: " + path);
        } catch (HttpClientErrorException e) {
            throw new GitProviderException("GitLab API error: " + e.getMessage());
        } catch (RestClientException e) {
            throw new GitProviderException("Git provider unreachable: " + e.getMessage(), e);
        } catch (Exception e) {
            throw new GitProviderException("Failed to fetch file content: " + e.getMessage(), e);
        }
    }
}
