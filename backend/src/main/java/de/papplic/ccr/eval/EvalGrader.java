package de.papplic.ccr.eval;

import de.papplic.ccr.eval.EvalProperties.EvalCaseDef;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

final class EvalGrader {

    private EvalGrader() {}

    static List<String> failedChecks(String output, EvalCaseDef testCase) {
        String haystack = output == null ? "" : output.toLowerCase(Locale.ROOT);
        List<String> failed = new ArrayList<>();

        if (testCase.mustContain() != null) {
            for (String phrase : testCase.mustContain()) {
                if (!haystack.contains(phrase.toLowerCase(Locale.ROOT))) {
                    failed.add("Fehlt: \"" + phrase + "\"");
                }
            }
        }
        if (testCase.mustNotContain() != null) {
            for (String phrase : testCase.mustNotContain()) {
                if (haystack.contains(phrase.toLowerCase(Locale.ROOT))) {
                    failed.add("Verboten enthalten: \"" + phrase + "\"");
                }
            }
        }
        return failed;
    }
}
