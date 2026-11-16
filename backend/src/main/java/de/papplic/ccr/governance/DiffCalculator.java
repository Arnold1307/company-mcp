package de.papplic.ccr.governance;

import de.papplic.ccr.common.LineDiff;
import de.papplic.ccr.governance.GovernanceModels.FileDiffDto;
import de.papplic.ccr.governance.GovernanceModels.SubmissionDiffDto;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

@Component
public class DiffCalculator {

    public SubmissionDiffDto compute(Map<String, String> baseFiles, Map<String, String> newFiles) {
        Map<String, String> base = baseFiles != null ? baseFiles : Map.of();
        Map<String, String> target = newFiles != null ? newFiles : Map.of();

        TreeSet<String> allPaths = new TreeSet<>(base.keySet());
        allPaths.addAll(target.keySet());

        List<FileDiffDto> diffs = new ArrayList<>();
        for (String path : allPaths) {
            String before = base.get(path);
            String after = target.get(path);
            String status = before == null ? "ADDED"
                    : after == null ? "REMOVED"
                    : before.equals(after) ? "UNCHANGED" : "MODIFIED";
            List<LineDiff.Line> lines = "UNCHANGED".equals(status) ? List.of() : LineDiff.diff(before, after);
            String unified = formatUnified(path, status, lines);
            diffs.add(new FileDiffDto(path, status, unified, lines));
        }
        return new SubmissionDiffDto(diffs);
    }

    private static String formatUnified(String path, String status, List<LineDiff.Line> lines) {
        if ("UNCHANGED".equals(status)) return "";
        StringBuilder sb = new StringBuilder();
        sb.append("--- ").append("ADDED".equals(status) ? "/dev/null" : "a/" + path).append('\n');
        sb.append("+++ ").append("REMOVED".equals(status) ? "/dev/null" : "b/" + path).append('\n');
        for (LineDiff.Line l : lines) {
            sb.append(l.unified()).append('\n');
        }
        return sb.toString();
    }
}
