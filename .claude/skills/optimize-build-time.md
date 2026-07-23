---
name: optimize-build-time
description: Profiles and optimizes Maven build time for TPR-Plattform
---

# Skill: Optimize Build Time

Profiles Maven and suggests optimizations.

## Usage

```
/optimize-build-time [target]
```

Arguments:
- `test` — Profile test execution
- `compile` — Profile compilation
- `package` — Profile full build
- (default) — Full analysis

## What This Does

1. **Profiles Maven execution**
   - Measures plugin execution times
   - Identifies bottleneck phases
   - Captures dependency resolution time
   - Reports test execution breakdown

2. **Analyzes dependency tree**
   - Finds unused dependencies
   - Identifies redundant transitive deps
   - Suggests BOM consolidation
   - Measures JAR size per dependency

3. **Checks build configuration**
   - Validates parallel execution settings
   - Reviews test filtering
   - Checks resource processing
   - Evaluates caching strategy

4. **Recommends optimizations**
   - Parallelization opportunities
   - Dependency exclusions
   - Plugin configuration tuning
   - Incremental build improvements

## Expected Output

```
## Build Time Analysis

### Current Build Profile

Full build (./mvnw clean package):
  Total: ~45 seconds
  
  Phase breakdown:
  - compile:          8s ⚠️ Can parallelize
  - test:            25s ⚠️ Slowest phase (Docker startup + tests)
  - package:          7s ✅ Good
  - deploy:           5s ✅ Good

### Test Execution Breakdown (25s)
- Docker startup (Testcontainers): 12s
- Database initialization (Flyway): 3s
- Test execution (36 tests):        8s
- Test cleanup/shutdown:             2s

### Optimization Recommendations

#### 1. Parallel Compilation (High Impact)
Current: Sequential compilation
Suggested: `-T 1C` (1 thread per core)

pom.xml update:
```xml
<plugin>
  <groupId>org.apache.maven.plugins</groupId>
  <artifactId>maven-compiler-plugin</artifactId>
  <configuration>
    <fork>true</fork>
    <useIncrementalCompilation>true</useIncrementalCompilation>
    <threads>4</threads>
  </configuration>
</plugin>
```

Estimated impact: 8s → 4s (-50%)

#### 2. Reuse Testcontainers Between Builds
Current: Fresh container per build
Suggested: Reuse=true in docker-compose

Environment variable:
TESTCONTAINERS_DOCKER_SOCKET_OVERRIDE=/var/run/docker.sock
TESTCONTAINERS_HOST_OVERRIDE=host.docker.internal

Estimated impact: -8s on rebuild

#### 3. Skip Tests in Quick Builds
Command: ./mvnw clean package -DskipTests

Use for:
- Feature branch builds
- Quick feedback loops

Reserve full tests for:
- CI/CD pipeline
- Pre-push verification

#### 4. Enable Maven Daemon (MvnD)
Install: mvn install -Dmvn.home=/path/to/mvn
Usage: mvnd clean package

Estimated impact: 45s → 35s (-22%) by reusing JVM

### Dependency Analysis

#### Largest Dependencies (by JAR size)
1. spring-ai-starter-mcp-server-webflux: ~3MB
2. jackson-databind: ~1.5MB
3. spring-boot-starter-data-jpa: ~2MB
4. postgresql driver: ~1MB
5. spring-security-web: ~2MB

Total: ~35MB (reasonable for Spring Boot)

#### Unused Dependencies
❌ None detected (all imports used)

#### Redundant Transitive Dependencies
- junit-jupiter v5.10.x (via spring-boot-starter-test)
- mockito v5.x (via spring-boot-starter-test)
- (Both appropriate for test scope)

### Recommended pom.xml Changes

```xml
<!-- Enable parallel compilation -->
<maven.compiler.fork>true</maven.compiler.fork>
<maven.compiler.threads>4</maven.compiler.threads>

<!-- Incremental compilation -->
<maven.compiler.useIncrementalCompilation>true</maven.compiler.useIncrementalCompilation>

<!-- Reuse Docker containers -->
<docker.reuse.containers>true</docker.reuse.containers>
```

### CI/CD Optimizations

#### GitHub Actions Workflow
- Cache .m2 repository (save 5-10s)
- Use matrix builds for parallel test suites
- Cache Docker layers (save 8-10s)

```yaml
- uses: actions/cache@v3
  with:
    path: ~/.m2/repository
    key: maven-${{ hashFiles('**/pom.xml') }}
    restore-keys: maven-

- name: Run tests in parallel
  run: ./mvnw test -T 1C
```

### Build Profile Recommendations

Create Maven profiles for different scenarios:

```xml
<!-- Quick build (skip tests, parallel compile) -->
<profile>
  <id>quick</id>
  <properties>
    <skipTests>true</skipTests>
    <maven.compiler.threads>4</maven.compiler.threads>
  </properties>
</profile>

<!-- CI build (full tests, no -DskipTests) -->
<profile>
  <id>ci</id>
  <properties>
    <maven.compiler.threads>4</maven.compiler.threads>
  </properties>
</profile>
```

Usage: ./mvnw clean package -Pquick

### Expected Improvements

| Scenario | Current | Optimized | Gain |
|----------|---------|-----------|------|
| Full clean build | 45s | 30s | -33% |
| Rebuild with cache | 45s | 28s | -38% |
| Quick (skip tests) | 15s | 8s | -47% |
| CI pipeline | 45s | 35s | -22% |

### Implementation Priority

1. **High Impact, Low Effort**: Parallel compilation, Maven daemon
2. **Medium Impact**: Docker container reuse
3. **CI-only**: GitHub Actions caching

Recommended quick wins: 15 minutes setup → 15-20s per build saved
```

## Running Build Profiling

```bash
# Profile full build
./mvnw clean package -DskipTests -Dspeed

# Profile test phase only
./mvnw test -Dspeed

# Show plugin timings
./mvnw -X clean compile 2>&1 | grep "Mojo execution"

# Analyze dependency tree
./mvnw dependency:tree -DoutputFile=dependency-tree.txt
```

## Related Skills

- `build-optimizer` agent — Full build pipeline analysis
- `optimize-cache-strategy` — Cache-related optimizations
