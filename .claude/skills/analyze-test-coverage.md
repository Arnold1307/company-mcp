---
name: analyze-test-coverage
description: Analyzes test coverage for TPR-Plattform and identifies untested code paths
---

# Skill: Analyze Test Coverage

Measures and improves code coverage.

## Usage

```
/analyze-test-coverage [module]
```

## What This Does

1. **Runs JaCoCo coverage report**
   - Generates coverage by class, method, line
   - Identifies uncovered code paths
   - Produces HTML report

2. **Identifies coverage gaps**
   - Below-80% coverage modules
   - Uncovered exception paths
   - Missing boundary case tests
   - Untested enum values

3. **Suggests missing tests**
   - Error cases (null, invalid, boundary)
   - Concurrent scenarios
   - RLS edge cases
   - Subscription opt-in/out combinations

4. **Validates test quality**
   - Assertions per test (recommend 2-5)
   - Test independence (no test pollution)
   - Fixture reuse efficiency

## Expected Output

```
## Test Coverage Analysis

### Overall Coverage
- Line Coverage: 84%
- Branch Coverage: 79%
- Method Coverage: 91%

### By Module

#### resolver/ (Highest Priority)
- Coverage: 92% ✅
- Tests: 4 comprehensive scenarios
- Gaps: Null projectId edge case
  - Suggest: Add test for resolver.resolve(tenant, user, null)

#### mcp/
- Coverage: 88% ✅ (improved in Task 7)
- Tests: 11 tests including transport/telemetry
- Gaps: None identified

#### catalog/
- Coverage: 81% ⚠️ (below target)
- Tests: Coverage incomplete
- Gaps:
  - Item deletion with active subscriptions
  - Version lifecycle edge cases
  - Concurrent subscription modifications
- Suggest: Add 3-4 tests to reach 90%

#### telemetry/
- Coverage: 76% ⚠️
- Tests: Limited test coverage
- Gaps:
  - Async event recording not verified
  - Telemetry error handling untested
- Suggest: Add async test framework (Awaitility)

#### iam/
- Coverage: 94% ✅ (excellent)
- Tests: Good coverage for auth flows

### Exception Path Coverage

#### Untested Exceptions
- McpToolProvider: "Invalid projectId format" (now tested ✅)
- ResolverService: NullPointerException in cache lookup
- TprItemRepository: Custom query exceptions

### Boundary Case Analysis

#### Enum Values
- ItemType: TOOL, PROMPT, RESOURCE ✅ all tested
- Enforcement: PFLICHT, STANDARD, OPTIONAL ✅ all tested
- VersionStatus: DRAFT, PUBLISHED, DEPRECATED, ARCHIVED ✅ coverage good

#### Numeric Boundaries
- Item count: 0, 1, large (1000+) ✅
- Version count: 0, 1, multiple ✅
- User subscription count: varies per user ✅

### Test Quality Metrics

- Avg assertions per test: 3.2 (good)
- Test setup complexity: moderate (seed data reuse ✅)
- Test isolation: @Transactional enforced ✅
- Flaky test rate: 0% (no known flakiness)

### Recommendations (Prioritized)

1. **Catalog module** (81% → 90%)
   - Add concurrent subscription change test
   - Add item delete with active items test
   - Estimated effort: 2 hours, test count: +4

2. **Telemetry module** (76% → 85%)
   - Add async event verification with Awaitility
   - Add error handling test (DB connection lost)
   - Estimated effort: 1.5 hours, test count: +3

3. **Resolver edge cases** (92% → 95%)
   - Add null projectId test (low coverage line)
   - Add cache miss scenario
   - Estimated effort: 1 hour, test count: +2

### Coverage Trend

- Task 1-6: 75% average
- After Task 7 fixes: 84% average (+9 points)
- Goal: 90% by Stage 2
```

## Running Coverage Locally

```bash
# Generate JaCoCo report
./mvnw clean test jacoco:report

# View report
open target/site/jacoco/index.html

# With mutation testing (PIT)
./mvnw clean test org.pitest:pitest-maven:mutationCoverage
open target/pit-reports/index.html
```

## Coverage Gates

Recommended CI/CD checks:
- Minimum 80% line coverage (fail if below)
- No coverage regression (fail if delta < -2%)
- New code must have 90%+ coverage

## Related Skills

- `test-optimizer` agent — General test quality analysis
- `profile-queries` — Ensures DB tests cover query patterns
