package de.adesso.ccr.governance;

import de.adesso.ccr.governance.GovernanceModels.MergeRequestInfo;
import de.adesso.ccr.governance.GovernanceModels.MergeRequestStatus;
import de.adesso.ccr.governance.GovernanceModels.NewMergeRequest;

import java.util.Collection;
import java.util.Map;

public interface MergeRequestGateway {
    MergeRequestInfo open(NewMergeRequest request);
    void pushFiles(String projectPath, String branch, String skillName, Map<String, String> files, String commitMessage);
    Map<Integer, MergeRequestStatus> statuses(String projectPath, Collection<Integer> iids);
    void close(String projectPath, int iid);
}
