package de.papplic.ccr.governance;

import de.papplic.ccr.governance.GovernanceModels.MergeRequestInfo;
import de.papplic.ccr.governance.GovernanceModels.MergeRequestStatus;
import de.papplic.ccr.governance.GovernanceModels.NewMergeRequest;

import java.util.Collection;
import java.util.Map;

public interface MergeRequestGateway {
    MergeRequestInfo open(NewMergeRequest request);
    void pushFiles(String projectPath, String branch, String skillName, Map<String, String> files, String commitMessage);
    Map<Integer, MergeRequestStatus> statuses(String projectPath, Collection<Integer> iids);
    void close(String projectPath, int iid);
}
