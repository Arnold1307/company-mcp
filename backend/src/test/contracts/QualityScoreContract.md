# Contract QualityScoreContract

## calculate(List findings): QualityScore

- Requires: `#findings != null`
- QS-1 Quality score is always between 0 and 100 inclusive: `#result != null and #result.score >= 0 and #result.score <= 100`
- QS-2 Finding and blocking counts match the input list: `#result != null and #result.findingCount == #findings.size() and #result.blockingCount == #findings.?[blocking].size()`
- QS-3 Score equals 100 minus severity deductions clamped at 0: `#result != null and #result.score == T(Math).max(0, 100 - (40 * #findings.?[severity.name() == 'CRITICAL'].size() + 20 * #findings.?[severity.name() == 'HIGH'].size() + 10 * #findings.?[severity.name() == 'MEDIUM'].size() + 5 * #findings.?[severity.name() == 'LOW'].size()))`
- QS-4 Blocking findings or scores below 50 yield RED: `#result != null and (!(#result.blockingCount > 0 or #result.score < 50) or #result.light.name() == 'RED')`
- QS-5 Non-blocking scores from 50 to 79 yield YELLOW, 80+ yield GREEN: `#result != null and (#result.blockingCount > 0 or #result.score < 50 or (#result.score < 80 ? #result.light.name() == 'YELLOW' : #result.light.name() == 'GREEN'))`
