package de.papplic.ccr.eval;

import de.papplic.ccr.common.BadInputException;
import de.papplic.ccr.eval.EvalProperties.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class EvalService {

    static final int MAX_SKILLS = 5;
    static final int MAX_CASES = 20;
    static final int MAX_CALLS = 120;
    static final int OUTPUT_LIMIT = 2000;

    private final EvalModelGateway gateway;
    private final EvalProperties properties;

    public List<EvalModelRef> availableModels() {
        return properties.models();
    }

    public EvalRunResponse run(EvalRunRequest request) {
        validate(request);

        List<CellResult> cells = new ArrayList<>();
        for (SkillVariant skill : request.skills()) {
            for (EvalModelRef model : request.models()) {
                for (EvalCaseDef testCase : request.cases()) {
                    cells.add(evaluate(skill, model, testCase));
                }
            }
        }
        return new EvalRunResponse(cells, summarize(cells));
    }

    private void validate(EvalRunRequest request) {
        if (request.skills().size() > MAX_SKILLS) {
            throw new BadInputException("Maximal " + MAX_SKILLS + " Skill-Versionen pro Lauf.");
        }
        if (request.cases().size() > MAX_CASES) {
            throw new BadInputException("Maximal " + MAX_CASES + " Testfälle pro Lauf.");
        }
        for (EvalModelRef model : request.models()) {
            boolean allowed = properties.models().stream()
                    .anyMatch(m -> m.provider() == model.provider() && m.model().equals(model.model()));
            if (!allowed) {
                throw new BadInputException("Modell nicht freigegeben: " + model.model());
            }
        }
        int calls = request.skills().size() * request.models().size() * request.cases().size();
        if (calls > MAX_CALLS) {
            throw new BadInputException("Zu viele Aufrufe (" + calls + "). Maximal " + MAX_CALLS + " pro Lauf.");
        }
    }

    private CellResult evaluate(SkillVariant skill, EvalModelRef model, EvalCaseDef testCase) {
        long start = System.nanoTime();
        try {
            String output = gateway.complete(model.provider(), model.model(), skill.markdown(), testCase.prompt());
            long latencyMs = (System.nanoTime() - start) / 1_000_000;
            List<String> failed = EvalGrader.failedChecks(output, testCase);
            return new CellResult(skill.label(), model.provider(), model.model(), testCase.name(),
                    failed.isEmpty(), failed, truncate(output), latencyMs, null);
        } catch (RuntimeException ex) {
            return new CellResult(skill.label(), model.provider(), model.model(), testCase.name(),
                    false, List.of(), null, (System.nanoTime() - start) / 1_000_000,
                    ex.getClass().getSimpleName() + ": " + ex.getMessage());
        }
    }

    private List<Summary> summarize(List<CellResult> cells) {
        Map<String, List<CellResult>> groups = new LinkedHashMap<>();
        for (CellResult cell : cells) {
            String key = cell.skill() + "|" + cell.provider() + "|" + cell.model();
            groups.computeIfAbsent(key, k -> new ArrayList<>()).add(cell);
        }

        List<Summary> summary = new ArrayList<>();
        for (List<CellResult> group : groups.values()) {
            CellResult first = group.getFirst();
            int passed = (int) group.stream().filter(CellResult::passed).count();
            int total = group.size();
            long avgLatency = (long) group.stream().mapToLong(CellResult::latencyMs).average().orElse(0);
            summary.add(new Summary(first.skill(), first.provider(), first.model(),
                    passed, total, total == 0 ? 0 : passed * 100 / total, avgLatency));
        }
        return summary;
    }

    private static String truncate(String output) {
        if (output == null || output.length() <= OUTPUT_LIMIT) return output;
        return output.substring(0, OUTPUT_LIMIT) + " …";
    }
}
