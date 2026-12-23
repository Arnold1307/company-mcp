# Claude Code Agents for TPR-Plattform

This directory documents the agents (both Claude Code built-ins and custom) used in the TPR-Plattform development.

## Built-in Claude Code Agents

### Claude Code Main Agent
- **Role:** Primary development assistant in VS Code / IDE
- **Tools:** Read, Write, Edit, Bash, PowerShell, Glob, Grep, Agent, etc.
- **Configuration:** Loads `.claude/launch.json` for dev servers; reads CLAUDE.md for project context

### Subagent-Driven Development (SDD) Agents

Used by `/superpowers:subagent-driven-development` skill to execute implementation plans.

#### Implementer Subagent
- **Model:** Sonnet (for integration tasks, full task context)
- **Responsibility:** Implement a single task from the plan
- **Process:** TDD (write failing test → implement → verify pass → commit)
- **Input:** Task brief + global constraints + interfaces from prior tasks
- **Output:** Report file with commit SHA, test results, concerns; code committed to git
- **Constraint:** No access to full plan (task-scoped isolation)

#### Task Reviewer Subagent
- **Model:** Haiku (for simpler reviews) or Sonnet (for complex reviews)
- **Responsibility:** Review one task's implementation
- **Process:** Spec compliance + code quality assessment
- **Input:** Task brief + implementer report + diff file + global constraints
- **Output:** Verdict (✅ Approved, ❌ Needs fixes, ⚠️ Cannot verify) + findings (Critical/Important/Minor)
- **Gate:** Critical or Important findings block approval; implementer must fix and re-review

#### Fix Subagent (Task Review Loop)
- **Model:** Sonnet (for complex fixes)
- **Responsibility:** Fix Critical and Important findings from review
- **Process:** TDD + re-run covering tests + report results
- **Input:** Task brief + review findings + implementer's report file
- **Output:** Updated report file with fix commit + test results
- **Re-review:** Task reviewer runs again on fixed code; if approved, task completes

#### Final Code Reviewer Subagent
- **Model:** Opus 4.8 (most capable, whole-branch complexity)
- **Responsibility:** Final review of all tasks on the branch
- **Process:** Spec compliance (vs. full design spec) + code quality + cross-task consistency
- **Input:** Full branch diff (from merge-base to HEAD) + all prior task reports
- **Output:** Whole-branch verdict + findings; blocks merge if Critical issues found

---

## Agent Dispatch Patterns (SDD Workflow)

### Per-Task Flow

```
Task Brief Extract
  ↓
Dispatch Implementer
  ├─ (if questions) Provide context → re-dispatch
  └─ (if done) Generate review package
       ↓
Dispatch Task Reviewer
  ├─ ✅ Approved → Mark complete, proceed to next task
  ├─ ❌ Issues found
  │    ↓
  │    Dispatch Fix Subagent
  │    ↓
  │    Generate new review package
  │    ↓
  │    Re-dispatch Task Reviewer (loop until approved)
  └─ ⚠️ Cannot verify → Controller resolves, then review
       ↓
All Tasks Complete
  ↓
Dispatch Final Code Reviewer (whole-branch)
  ├─ ✅ Approved → Ready to merge
  └─ ❌ Issues found → Dispatch fix subagent, re-review
```

### Model Selection (Cost Optimization)

| Agent | Role | Model(s) Used | Reasoning |
|-------|------|---------------|-----------|
| Implementer | Implement 1 task | Sonnet | Multi-file coordination, TDD, judgment calls |
| Task Reviewer (simple) | Review small diffs | Haiku | Pattern matching, straightforward code review |
| Task Reviewer (complex) | Review large diffs | Sonnet | Subtle bugs, cross-cutting changes, judgment |
| Fix Subagent | Fix findings | Sonnet | Context rebuilding, must handle complex cases |
| Final Reviewer | Whole-branch review | Opus 4.8 | Highest capability for cross-task consistency, design alignment |

---

## Agent Instructions & Context

### What Each Agent Gets (Isolation & Efficiency)

**Implementer:**
- Task brief (extracted from plan via `task-brief` script)
- Global constraints (verbatim from plan)
- Interfaces from prior tasks (exact signatures)
- Report file path
- Nothing about other tasks or the broader plan

**Task Reviewer:**
- Task brief (same as implementer)
- Implementer's report file
- Review package (diff file with commits, stat summary, full diff)
- Global constraints (same as implementer)
- No other task reports; no full plan

**Final Code Reviewer:**
- Full branch diff (generated via `review-package MERGE_BASE HEAD`)
- All prior task reports (summarized)
- Full design spec + plan (for spec compliance check)
- No isolation; full context for cross-task consistency

### How Agents Communicate

- **Implementer → Controller:** Status (DONE/DONE_WITH_CONCERNS/NEEDS_CONTEXT/BLOCKED) + commit SHA + test summary + concerns file path
- **Reviewer → Controller:** Verdict (✅/❌/⚠️) + findings (by severity) + report in structured format
- **Fix Subagent → Controller:** Same as implementer (status + commit + tests)
- **All → git:** Commits with descriptive messages ending in `Co-Authored-By: Claude <noreply@anthropic.com>`

---

## Stage 1 SDD Execution Summary

### Tasks 1-6: Approved (36 Tests Pass, 0 Regressions)

| # | Task | Model | Status | Issues Found | Commits |
|---|------|-------|--------|--------------|---------|
| 1 | Bootstrap | Sonnet | ✅ | Minor (Jackson BOM bump scope) | 649e598 |
| 2 | Domain Model | Sonnet | ✅ | Important (V3 migration + RLS fixes) | 2562eb6 |
| 3 | Auth | Sonnet | ✅ | Important (V4 migration for PAT ownership) | c97ac9f |
| 4 | Resolver | Sonnet | ✅ | None | 2a42b57 |
| 5 | Catalog Services | Sonnet | ✅ | Important (real delete guard, test isolation) | 13a7233 |
| 6 | REST API | Sonnet | ✅ | Important (request validation recommendations) | 6247481 |

### Task 7: In Review Loop

| # | Task | Model | Status | Issues Found | Commits |
|---|------|-------|--------|--------------|---------|
| 7 | MCP Adapter | Sonnet (impl), Sonnet (review) | ⚠️ PENDING FIXES | Critical (tenant-isolation bypass) + 4 Important | cc36cb3 |

**Critical Issue:** `McpToolProvider` uses client-supplied tenant from headers instead of authenticated principal's tenant → cross-tenant data leak.

**Fix:** Apply manual fixes (see CLAUDE.md) and re-run final review.

---

## Known Spend Limit Issue

SDD execution hit the monthly spend limit while dispatching the fix subagent for Task 7. The fix subagent was terminated mid-work and cannot be resumed in this session. Task 7 requires **manual fixes** before final review can proceed.

**Workaround for Stage 2 (if using SDD again):**
- Dispatch implementer with lower-cost model (Haiku) for simpler tasks
- Use fix subagent only for Critical findings, not all Important findings
- Consider parallel agent dispatch for independent tasks (different Git worktrees)

---

## Recommendations for Future Stages

### Stage 2: Angular Portal
- **Complexity:** Frontend + backend integration; moderate complexity
- **Recommendation:** Use SDD with Sonnet implementers, Haiku reviewers
- **Expected tasks:** 5-8 (login, CRUD UI, role management, telemetry dashboard)
- **Cost:** Monitor spend; consider batching reviews to reduce agent invocations

### Stage 3: OAuth2 Integration
- **Complexity:** Auth redesign; moderate-to-high complexity
- **Recommendation:** SDD with Sonnet throughout; use final Opus reviewer for cross-task auth consistency
- **Expected tasks:** 3-5 (Entra ID config, token refresh, OIDC flow, migration)
- **Cost:** Auth changes are high-risk; invest in thorough review

### Stage 4: Dynamic Skills & pgvector
- **Complexity:** High (new search capability, dynamic registration)
- **Recommendation:** SDD with specialized agents (vector research, search optimization)
- **Expected tasks:** 4-6 (embeddings, pgvector schema, dynamic prompts/resources, search endpoint)
- **Cost:** May require research agents; budget accordingly

---

## Configuration Files

- `.claude/launch.json` — Dev server configurations (Spring Boot, Docker Postgres)
- `.claude/skills/README.md` — Skill index
- `.claude/agents/README.md` — Agent documentation (this file)

---

## Governance Agent

- [`governance-reviewer`](governance-reviewer.md): read-only review of skill approval, model gateway, classification, budget, and audit chain.

---

## Optimization Agents

Four specialized agents for optimizing different aspects of TPR-Plattform:

### performance-analyzer
- **Model**: Sonnet
- **Focus**: Database query optimization, caching strategy, virtual thread tuning, MCP tool latency
- **Use when**: "skill_search is slow", "profile resolver queries", "optimize virtual thread pool"
- **Tools**: Grep, Bash (profiling), Read

### security-analyzer
- **Model**: Sonnet
- **Focus**: RLS enforcement, tenant isolation, PAT token handling, attack simulation
- **Use when**: "audit RLS", "test cross-tenant access", "verify Task 7 fixes", "check token leakage"
- **Tools**: Grep, Read, Bash (security tests)

### test-optimizer
- **Model**: Haiku
- **Focus**: Coverage analysis, slow test identification, mutation testing, test quality
- **Use when**: "find untested code", "why is test suite slow?", "suggest missing tests"
- **Tools**: Bash (JaCoCo, Pitest), Grep, Read

### build-optimizer
- **Model**: Haiku
- **Focus**: Maven performance, Docker optimization, JAR size analysis, CI/CD improvements
- **Use when**: "why does Maven take so long?", "reduce Docker image size", "speed up CI"
- **Tools**: Bash (Maven profiling), Read (pom.xml, Dockerfile)

### How to Invoke

```
@Agent(type="performance-analyzer")
"profile resolver cache effectiveness"

@Agent(type="security-analyzer")
"audit RLS enforcement under production load"

@Agent(type="test-optimizer")
"find the slowest 5 tests and suggest improvements"

@Agent(type="build-optimizer")
"profile Maven build and suggest optimizations"
```

---

**Status:** Stage 1 complete; Stage 2 ready for planning  
**Last Updated:** 2026-07-23  
**Optimization Agents:** 4 new agents (performance, security, testing, build)  
**Optimization Skills:** 5 new skills (profile-queries, cache, RLS audit, coverage, build-time)  
**SDD Sessions:** 1 (Tasks 1-7, all implemented, 6 approved, Task 7 all critical/important issues fixed)
