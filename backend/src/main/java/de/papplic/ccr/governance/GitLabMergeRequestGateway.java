package de.papplic.ccr.governance;

import de.papplic.ccr.governance.GovernanceModels.MergeRequestInfo;
import de.papplic.ccr.governance.GovernanceModels.MergeRequestStatus;
import de.papplic.ccr.governance.GovernanceModels.NewMergeRequest;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

@Component
@ConditionalOnProperty(prefix = "kanon.gitlab", name = "enabled", havingValue = "true")
public class GitLabMergeRequestGateway implements MergeRequestGateway {

    private final RestClient rest;
    private final String targetBranch;

    public GitLabMergeRequestGateway(GitLabProperties props) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout((int) props.connectTimeout().toMillis());
        factory.setReadTimeout((int) props.requestTimeout().toMillis());
        this.rest = RestClient.builder()
                .baseUrl(props.baseUrl() + "/api/v4")
                .defaultHeader("PRIVATE-TOKEN", props.token() != null ? props.token() : "")
                .requestFactory(factory)
                .build();
        this.targetBranch = props.targetBranch();
    }

    @Override
    public MergeRequestInfo open(NewMergeRequest request) {
        String project = request.projectPath();
        rest.post().uri("/projects/{project}/repository/branches", project)
                .body(Map.of("branch", request.branch(), "ref", targetBranch))
                .retrieve().toBodilessEntity();

        List<Map<String, Object>> actions = request.files().entrySet().stream()
                .map(file -> Map.<String, Object>of(
                        "action", "create",
                        "file_path", "skills/" + request.skillName() + "/" + file.getKey(),
                        "content", file.getValue()))
                .toList();
        rest.post().uri("/projects/{project}/repository/commits", project)
                .body(Map.of("branch", request.branch(), "commit_message", request.title(), "actions", actions))
                .retrieve().toBodilessEntity();

        Map<String, Object> mr = rest.post().uri("/projects/{project}/merge_requests", project)
                .body(Map.of(
                        "source_branch", request.branch(),
                        "target_branch", targetBranch,
                        "title", request.title(),
                        "description", request.description(),
                        "remove_source_branch", true,
                        "labels", "kanon/new"))
                .retrieve().body(new ParameterizedTypeReference<>() {});

        return new MergeRequestInfo(
                project,
                request.branch(),
                ((Number) mr.get("iid")).intValue(),
                (String) mr.get("web_url"),
                ((String) mr.get("state")).toUpperCase());
    }

    @Override
    public void pushFiles(String projectPath, String branch, String skillName, Map<String, String> files, String commitMessage) {
        List<Map<String, Object>> actions = new TreeMap<>(files).entrySet().stream()
                .map(file -> {
                    String path = "skills/" + skillName + "/" + file.getKey();
                    return Map.<String, Object>of(
                            "action", fileExists(projectPath, path, branch) ? "update" : "create",
                            "file_path", path,
                            "content", file.getValue());
                })
                .toList();
        if (actions.isEmpty()) return;
        rest.post().uri("/projects/{project}/repository/commits", projectPath)
                .body(Map.of("branch", branch, "commit_message", commitMessage, "actions", actions))
                .retrieve().toBodilessEntity();
    }

    private boolean fileExists(String projectPath, String filePath, String branch) {
        try {
            rest.get().uri("/projects/{project}/repository/files/{file}?ref={ref}", projectPath, filePath, branch)
                    .retrieve().toBodilessEntity();
            return true;
        } catch (HttpClientErrorException.NotFound e) {
            return false;
        }
    }

    @Override
    public Map<Integer, MergeRequestStatus> statuses(String projectPath, Collection<Integer> iids) {
        if (iids.isEmpty()) return Map.of();
        List<Map<String, Object>> response = rest.get()
                .uri(uriBuilder -> {
                    var builder = uriBuilder.path("/projects/{project}/merge_requests");
                    iids.forEach(iid -> builder.queryParam("iids[]", iid));
                    return builder.queryParam("per_page", 100).build(projectPath);
                })
                .retrieve().body(new ParameterizedTypeReference<>() {});
        Map<Integer, MergeRequestStatus> statuses = new HashMap<>();
        if (response == null) return statuses;
        for (Map<String, Object> mr : response) {
            int iid = ((Number) mr.get("iid")).intValue();
            Object pipeline = mr.get("head_pipeline");
            String pipelineStatus = pipeline instanceof Map<?, ?> map && map.get("status") != null
                    ? mapPipelineStatus(String.valueOf(map.get("status")))
                    : "PENDING";
            statuses.put(iid, new MergeRequestStatus(((String) mr.get("state")).toUpperCase(), pipelineStatus));
        }
        return statuses;
    }

    @Override
    public void close(String projectPath, int iid) {
        rest.put().uri("/projects/{project}/merge_requests/{iid}", projectPath, iid)
                .body(Map.of("state_event", "close"))
                .retrieve().toBodilessEntity();
    }

    private static String mapPipelineStatus(String gitlabStatus) {
        return switch (gitlabStatus.toLowerCase()) {
            case "created", "waiting_for_resource", "preparing", "pending", "scheduled" -> "PENDING";
            case "running" -> "RUNNING";
            case "success" -> "SUCCESS";
            case "failed", "canceled", "skipped" -> "FAILED";
            default -> gitlabStatus.toUpperCase();
        };
    }
}
