package de.papplic.ccr.discover;

import de.papplic.ccr.common.BadInputException;
import de.papplic.ccr.common.GitProviderException;
import de.papplic.ccr.common.NotFoundException;
import de.papplic.ccr.common.RuleViolationException;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.util.UriUtils;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.stream.Collectors;

public class GitHubProviderService implements GitProviderService {

    private final String baseUrl;
    private final RestClient restClient;
    private final ObjectMapper objectMapper;

    public GitHubProviderService(String baseUrl, String token, ObjectMapper objectMapper) {
        this(RestClient.builder(), baseUrl, token, objectMapper);
    }

    GitHubProviderService(RestClient.Builder builder, String baseUrl, String token, ObjectMapper objectMapper) {
        this.baseUrl = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        if (token != null && !token.isBlank()) {
            builder.defaultHeader("Authorization", "Bearer " + token);
        }
        builder.defaultHeader("Accept", "application/vnd.github+json");
        builder.defaultHeader("X-GitHub-Api-Version", "2022-11-28");
        this.restClient = builder.build();
        this.objectMapper = objectMapper;
    }

    @Override
    public List<RemoteSkillFile> listSkillFiles(String fullName) {
        RepoPathValidator.requireSafeFullName(fullName);
        try {
            String json = restClient.get()
                    .uri(URI.create(baseUrl + "/repos/" + encodeSegments(fullName) + "/git/trees/HEAD?recursive=1"))
                    .retrieve()
                    .body(String.class);
            JsonNode root = objectMapper.readTree(json);
            if (root.path("truncated").asBoolean(false)) {
                throw new RuleViolationException(
                        "Das Repository ist zu groß, um alle Skills aufzulisten. Bitte Skills einzeln per Pfad importieren.");
            }
            List<RemoteSkillFile> result = new ArrayList<>();
            for (JsonNode node : root.path("tree")) {
                String type = node.path("type").asText();
                String path = node.path("path").asText();
                if ("blob".equals(type) && path.endsWith(".md")) {
                    String name = path.substring(path.lastIndexOf('/') + 1);
                    result.add(new RemoteSkillFile(path, name));
                }
            }
            return result;
        } catch (BadInputException | NotFoundException | RuleViolationException | GitProviderException e) {
            throw e;
        } catch (HttpClientErrorException.NotFound e) {
            throw new NotFoundException("Repository not found or inaccessible: " + fullName);
        } catch (HttpClientErrorException e) {
            throw new GitProviderException("GitHub API error: " + e.getMessage());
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
            String json = restClient.get()
                    .uri(URI.create(baseUrl + "/repos/" + encodeSegments(fullName)
                            + "/contents/" + encodeSegments(path)))
                    .retrieve()
                    .body(String.class);
            JsonNode root = objectMapper.readTree(json);
            String encoding = root.path("encoding").asText();
            if ("none".equals(encoding)) {
                throw new RuleViolationException("Datei ist zu groß für den Import: " + path);
            }
            String content = root.path("content").asText();
            if ("base64".equals(encoding)) {
                content = content.replaceAll("\\s", "");
                return new String(Base64.getDecoder().decode(content), StandardCharsets.UTF_8);
            }
            return content;
        } catch (BadInputException | NotFoundException | RuleViolationException | GitProviderException e) {
            throw e;
        } catch (HttpClientErrorException.NotFound e) {
            throw new NotFoundException("File not found: " + path);
        } catch (HttpClientErrorException e) {
            throw new GitProviderException("GitHub API error: " + e.getMessage());
        } catch (RestClientException e) {
            throw new GitProviderException("Git provider unreachable: " + e.getMessage(), e);
        } catch (Exception e) {
            throw new GitProviderException("Failed to fetch file content: " + e.getMessage(), e);
        }
    }

    private static String encodeSegments(String value) {
        return Arrays.stream(value.split("/"))
                .map(segment -> UriUtils.encodePathSegment(segment, StandardCharsets.UTF_8))
                .collect(Collectors.joining("/"));
    }
}
