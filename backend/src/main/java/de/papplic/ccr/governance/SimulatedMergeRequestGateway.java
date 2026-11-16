package de.papplic.ccr.governance;

import de.papplic.ccr.governance.GovernanceModels.MergeRequestInfo;
import de.papplic.ccr.governance.GovernanceModels.MergeRequestStatus;
import de.papplic.ccr.governance.GovernanceModels.NewMergeRequest;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

@Component
@ConditionalOnProperty(prefix = "kanon.gitlab", name = "enabled", havingValue = "false", matchIfMissing = true)
@Slf4j
public class SimulatedMergeRequestGateway implements MergeRequestGateway {

    private final String baseUrl;
    private final Duration mergeAfter;
    private final AtomicInteger nextIid = new AtomicInteger(1000);
    private final Map<String, Instant> openedAt = new ConcurrentHashMap<>();
    private final Map<String, Boolean> closed = new ConcurrentHashMap<>();

    public SimulatedMergeRequestGateway(GitLabProperties props) {
        String rawBase = props.baseUrl() != null ? props.baseUrl() : "https://gitlab.com";
        this.baseUrl = rawBase.endsWith("/") ? rawBase.substring(0, rawBase.length() - 1) : rawBase;
        this.mergeAfter = props.simulate().mergeAfter();
    }

    @Override
    public MergeRequestInfo open(NewMergeRequest request) {
        int iid = nextIid.incrementAndGet();
        String key = key(request.projectPath(), iid);
        openedAt.put(key, Instant.now());
        String webUrl = baseUrl + "/" + request.projectPath() + "/-/merge_requests/" + iid;
        log.info("Simulierter MR angelegt: {} (Branch {}, Autor {})", webUrl, request.branch(), request.authorName());
        return new MergeRequestInfo(request.projectPath(), request.branch(), iid, webUrl, "OPENED");
    }

    @Override
    public Map<Integer, MergeRequestStatus> statuses(String projectPath, Collection<Integer> iids) {
        Instant now = Instant.now();
        Map<Integer, MergeRequestStatus> statuses = new HashMap<>();
        for (Integer iid : iids) {
            String key = key(projectPath, iid);
            Instant opened = openedAt.get(key);
            if (opened == null) continue;
            if (Boolean.TRUE.equals(closed.get(key))) {
                statuses.put(iid, new MergeRequestStatus("CLOSED", null));
            } else if (Duration.between(opened, now).compareTo(mergeAfter) >= 0) {
                statuses.put(iid, new MergeRequestStatus("MERGED", "SUCCESS"));
            } else {
                statuses.put(iid, new MergeRequestStatus("OPENED", "RUNNING"));
            }
        }
        return statuses;
    }

    @Override
    public void pushFiles(String projectPath, String branch, String skillName, Map<String, String> files, String commitMessage) {
        log.info("Simulierte Nachbesserung für {}/{} ({} Dateien)", projectPath, branch, files.size());
    }

    @Override
    public void close(String projectPath, int iid) {
        String key = key(projectPath, iid);
        if (openedAt.containsKey(key)) {
            closed.put(key, true);
            log.info("Simulierter MR geschlossen: {}/{} (iid {})", baseUrl, projectPath, iid);
        }
    }

    private static String key(String projectPath, int iid) {
        return projectPath + "#" + iid;
    }
}
