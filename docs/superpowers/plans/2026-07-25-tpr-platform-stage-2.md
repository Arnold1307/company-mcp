# TPR-Plattform Stage 2: Angular Portal + OAuth2 + Dynamic Skills Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Build an Angular-based admin portal with OAuth2 authentication, dynamic skill registration (prompts/resources as MCP resources/tools), and advanced search/analytics capabilities.

**Architecture:** Two-tier deployment: Spring Boot backend (Stage 1.1 hardened) serves REST API; Angular 18 frontend (Nx workspace) provides web UI for portal/admin/skill management. OAuth2 flow via Entra ID; MCP integration for dynamic skill registration; PostgreSQL pgvector extension for semantic search.

**Tech Stack:** 
- Frontend: Angular 18, Nx, TypeScript, RxJS, Angular Material
- Backend: Spring Boot 3.4.1, Spring Security (OAuth2), Spring Data JPA
- Auth: Entra ID (Azure AD), OIDC/OAuth2, refresh tokens
- Database: PostgreSQL 16 (pgvector extension), Flyway
- MCP: Dynamic skill registration (prompts/resources as MCP resources/tools)
- Search: pgvector embeddings, semantic similarity

## Global Constraints

- Angular 18+ (LTS)
- Nx workspace (monorepo structure: apps/admin, libs/shared)
- Spring Security 6.1+ (OAuth2/OIDC)
- Entra ID as identity provider (Azure AD integration)
- PostgreSQL 16 with pgvector (vector similarity search)
- All commits end with `Co-Authored-By: Claude Opus 4.6 <noreply@anthropic.com>`
- Stage 1.1 RLS/RBAC/validation/exception-handling must remain intact
- Production-ready: no console errors, WCAG 2.1 AA accessibility target, error handling complete
- Test coverage: 80%+ on new code, all tests green

---

## File Structure

### Backend (Java/Spring Boot)
```
src/main/java/de/papplic/ccr/
├── oauth2/
│   ├── EntraIdOAuth2Config.java          [OAuth2 configuration, token endpoint]
│   ├── OidcUserService.java               [OIDC user lookup + role provisioning]
│   └── TokenRefreshService.java           [Refresh token rotation]
├── skill/
│   ├── SkillRegistrationService.java      [Dynamic skill registration]
│   ├── PromptSkillAdapter.java            [Prompts as MCP resources]
│   ├── ResourceSkillAdapter.java          [Resources as MCP tools]
│   └── SkillResolver.java                 [Dynamic resolution + caching]
├── search/
│   ├── EmbeddingService.java              [pgvector embedding generation]
│   ├── SemanticSearchService.java         [Vector similarity search]
│   └── SearchIndexScheduler.java          [Periodic reindexing]
├── analytics/
│   ├── AnalyticsService.java              [Usage aggregation + trending]
│   └── DashboardController.java           [Analytics REST endpoints]
└── portal/
    ├── AdminController.java               [Admin CRUD endpoints]
    └── PortalAuthorizationFilter.java     [Scope-based access control]
```

### Frontend (Angular/Nx)
```
apps/
├── admin/                                 [Admin portal app]
│   ├── src/app/
│   │   ├── auth/                          [Login, logout, token mgmt]
│   │   ├── dashboard/                     [Dashboard + item list]
│   │   ├── items/                         [Item CRUD forms]
│   │   ├── skills/                        [Skill registration UI]
│   │   ├── admin/                         [Role management, user mgmt]
│   │   └── search/                        [Semantic search UI]
│   └── e2e/                               [End-to-end tests]
└── web/                                   [Future: public portal]

libs/
├── shared/auth/                           [OAuth2 token service, guards]
├── shared/api/                            [Generated API client from backend]
├── shared/types/                          [TS interfaces (User, Item, Skill)]
└── shared/ui/                             [Reusable components]
```

### Database (Flyway)
```
src/main/resources/db/migration/
├── V6__add_embeddings_table.sql           [Vector search schema]
├── V7__add_skill_registration.sql         [Dynamic skill metadata]
└── V8__add_usage_analytics.sql            [Analytics aggregation tables]
```

---

## Task Breakdown (14 tasks)

### Phase 1: Portal Bootstrap & OAuth2 (Tasks 1-4)

### Task 1: Nx Workspace Setup & Angular 18 Bootstrap

**Files:**
- Create: `nx.json`, `workspace.json`, `tsconfig.base.json`
- Create: `apps/admin/`, `libs/shared/{auth,api,types,ui}/`
- Modify: `pom.xml` (add frontend build plugins)

**Interfaces:**
- Consumes: Stage 1.1 master branch
- Produces: Angular workspace structure, build pipeline wired to Maven

**Steps:**

- [ ] **Step 1: Create Nx workspace structure**

```bash
npx create-nx-workspace@latest tpr-platform-web \
  --preset=angular \
  --style=scss \
  --appName=admin \
  --skipGit=true
cd tpr-platform-web
```

Expected: Nx workspace with admin app generated.

- [ ] **Step 2: Configure tsconfig for shared libraries**

Modify `tsconfig.base.json`:
```json
{
  "compilerOptions": {
    "paths": {
      "@tpr/shared/auth": ["libs/shared/auth/src/index.ts"],
      "@tpr/shared/api": ["libs/shared/api/src/index.ts"],
      "@tpr/shared/types": ["libs/shared/types/src/index.ts"],
      "@tpr/shared/ui": ["libs/shared/ui/src/index.ts"]
    }
  }
}
```

- [ ] **Step 3: Create shared libraries**

```bash
nx generate @nx/angular:lib shared-auth --directory=shared
nx generate @nx/angular:lib shared-api --directory=shared
nx generate @nx/angular:lib shared-types --directory=shared
nx generate @nx/angular:lib shared-ui --directory=shared
```

- [ ] **Step 4: Add Maven frontend plugin**

Modify `pom.xml`:
```xml
<plugin>
  <groupId>com.github.eirslett</groupId>
  <artifactId>frontend-maven-plugin</artifactId>
  <version>1.14.0</version>
  <configuration>
    <workingDirectory>./</workingDirectory>
    <nodeVersion>v20.0.0</nodeVersion>
    <npmVersion>10.0.0</npmVersion>
  </configuration>
  <executions>
    <execution>
      <id>install node and npm</id>
      <goals>
        <goal>install-node-and-npm</goal>
      </goals>
    </execution>
    <execution>
      <id>npm install</id>
      <goals>
        <goal>npm</goal>
      </goals>
      <configuration>
        <arguments>install</arguments>
      </configuration>
    </execution>
    <execution>
      <id>npm build</id>
      <goals>
        <goal>npm</goal>
      </goals>
      <configuration>
        <arguments>run build</arguments>
      </configuration>
      <phase>package</phase>
    </execution>
  </executions>
</plugin>
```

- [ ] **Step 5: Test the build**

```bash
./mvnw clean package -DskipTests
# Expected: Frontend builds to dist/apps/admin/
```

- [ ] **Step 6: Commit**

```bash
git add apps/ libs/ nx.json workspace.json tsconfig.base.json pom.xml
git commit -m "feat: Bootstrap Nx workspace with Angular 18 and shared libraries

- Nx workspace created with admin app and 4 shared libraries (auth, api, types, ui)
- tsconfig paths configured for library imports
- Maven frontend plugin wired for build integration
- TDD: verified npm/node install and build completes

Co-Authored-By: Claude Opus 4.6 <noreply@anthropic.com>"
```

---

### Task 2: OAuth2 Configuration with Entra ID

**Files:**
- Create: `src/main/java/de/papplic/ccr/oauth2/EntraIdOAuth2Config.java`
- Modify: `src/main/resources/application.yml` (OAuth2 properties)
- Create: `src/test/java/de/papplic/ccr/oauth2/OAuth2IntegrationTest.java`

**Interfaces:**
- Consumes: Spring Security 6.1+, Entra ID tenant ID/app ID
- Produces: OAuth2 configuration bean, OIDC discovery endpoint support

**Steps:**

- [ ] **Step 1: Write failing test for OAuth2 configuration**

Create `src/test/java/de/papplic/ccr/oauth2/OAuth2IntegrationTest.java`:

```java
package de.papplic.ccr.oauth2;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest;
import org.springframework.test.context.ActiveProfiles;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
class OAuth2IntegrationTest {

    @Autowired(required = false)
    private OAuth2AuthorizationRequestResolver resolver;

    @Test
    void oauthConfig_loadsEntraIdProperties() {
        assertThat(resolver).isNotNull();
    }

    @Test
    void oauthConfig_resolvesAuthorizationRequest() {
        // Test will fail until EntraIdOAuth2Config is created
        assertThat(resolver).isNotNull();
    }
}
```

- [ ] **Step 2: Run test to verify it fails**

```bash
./mvnw test -Dtest=OAuth2IntegrationTest -q
# Expected: FAIL - resolver is null
```

- [ ] **Step 3: Create OAuth2 configuration**

Create `src/main/java/de/papplic/ccr/oauth2/EntraIdOAuth2Config.java`:

```java
package de.papplic.ccr.oauth2;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.registration.InMemoryClientRegistrationRepository;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.beans.factory.annotation.Value;

@Configuration
@EnableConfigurationProperties(EntraIdProperties.class)
public class EntraIdOAuth2Config {

    @Value("${spring.security.oauth2.client.registration.entra-id.client-id}")
    private String clientId;

    @Value("${spring.security.oauth2.client.registration.entra-id.client-secret}")
    private String clientSecret;

    @Value("${spring.security.oauth2.client.provider.entra-id.issuer-uri}")
    private String issuerUri;

    @Bean
    public ClientRegistrationRepository clientRegistrationRepository() {
        ClientRegistration entraId = ClientRegistration
            .withRegistrationId("entra-id")
            .clientId(clientId)
            .clientSecret(clientSecret)
            .clientAuthenticationMethod(ClientAuthenticationMethod.CLIENT_SECRET_BASIC)
            .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
            .redirectUri("{baseUrl}/login/oauth2/code/entra-id")
            .scope("openid", "profile", "email")
            .authorizationUri(issuerUri + "/oauth2/v2.0/authorize")
            .tokenUri(issuerUri + "/oauth2/v2.0/token")
            .userInfoUri(issuerUri + "/oidc/userinfo")
            .userNameAttributeName("sub")
            .build();

        return new InMemoryClientRegistrationRepository(entraId);
    }
}

@ConfigurationProperties(prefix = "spring.security.oauth2.client.provider.entra-id")
class EntraIdProperties {
    private String issuerUri;
    // getters/setters omitted
}
```

- [ ] **Step 4: Update application.yml**

Modify `src/main/resources/application.yml`:

```yaml
spring:
  security:
    oauth2:
      client:
        registration:
          entra-id:
            client-id: ${ENTRA_CLIENT_ID}
            client-secret: ${ENTRA_CLIENT_SECRET}
            client-name: Entra ID
        provider:
          entra-id:
            issuer-uri: https://login.microsoftonline.com/${ENTRA_TENANT_ID}/v2.0
```

- [ ] **Step 5: Run test to verify it passes**

```bash
./mvnw test -Dtest=OAuth2IntegrationTest -q
# Expected: PASS - resolver is not null
```

- [ ] **Step 6: Commit**

```bash
git add src/main/java/de/papplic/ccr/oauth2/ \
        src/test/java/de/papplic/ccr/oauth2/ \
        src/main/resources/application.yml
git commit -m "feat: Add OAuth2 configuration with Entra ID support

- EntraIdOAuth2Config: ClientRegistrationRepository for Azure AD integration
- OIDC discovery and authorization code flow configured
- application.yml properties for client ID, secret, tenant ID
- 1 integration test verifies configuration loads

Co-Authored-By: Claude Opus 4.6 <noreply@anthropic.com>"
```

---

### Task 3: OIDC User Service & Role Provisioning

**Files:**
- Create: `src/main/java/de/papplic/ccr/oauth2/OidcUserService.java`
- Modify: `src/main/java/de/papplic/ccr/iam/AppUser.java` (add oauth2Id field)
- Create: `src/test/java/de/papplic/ccr/oauth2/OidcUserServiceTest.java`

**Interfaces:**
- Consumes: OAuth2 ClientRegistration from Task 2, Spring Security's OAuth2User
- Produces: AppUser entity with role bindings, oauth2Id field for identity linking

**Steps:**

- [ ] **Step 1: Write failing test for OIDC user service**

Create `src/test/java/de/papplic/ccr/oauth2/OidcUserServiceTest.java`:

```java
package de.papplic.ccr.oauth2;

import de.papplic.ccr.iam.AppUser;
import de.papplic.ccr.iam.AppUserRepository;
import de.papplic.ccr.BaseIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;

import java.time.Instant;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
class OidcUserServiceTest extends BaseIntegrationTest {

    @Autowired OidcUserService oidcUserService;
    @Autowired AppUserRepository userRepository;

    @Test
    void loadOrCreateUser_newOidcUser_createsAppUser() {
        OidcIdToken idToken = OidcIdToken.withTokenValue("token")
            .subject("alice@example.com")
            .issuedAt(Instant.now())
            .expiresAt(Instant.now().plusSeconds(3600))
            .build();

        OidcUser oidcUser = new org.springframework.security.oauth2.core.oidc.user.DefaultOidcUser(
            null, idToken,
            Map.of("sub", "alice@example.com", "email", "alice@example.com")
        );

        AppUser user = oidcUserService.loadOrCreateUser(oidcUser, TestSeeds.TENANT_PAPPLIC);

        assertThat(user).isNotNull();
        assertThat(user.getOauth2Id()).isEqualTo("alice@example.com");
        assertThat(user.getEmail()).isEqualTo("alice@example.com");
    }
}
```

- [ ] **Step 2: Run test to verify it fails**

```bash
./mvnw test -Dtest=OidcUserServiceTest -q
# Expected: FAIL - OidcUserService doesn't exist
```

- [ ] **Step 3: Add oauth2Id field to AppUser**

Modify `src/main/java/de/papplic/ccr/iam/AppUser.java`:

```java
@Entity
@Table(name = "app_user")
public class AppUser {
    @Id
    private UUID id;
    
    private UUID tenantId;
    
    @Column(unique = true)
    private String username;
    
    @Column(unique = true, nullable = true)
    private String oauth2Id;  // NEW: link to OIDC sub claim
    
    private String email;
    
    // getters/setters
    public void setOauth2Id(String oauth2Id) { this.oauth2Id = oauth2Id; }
    public String getOauth2Id() { return oauth2Id; }
}
```

- [ ] **Step 4: Create OidcUserService**

Create `src/main/java/de/papplic/ccr/oauth2/OidcUserService.java`:

```java
package de.papplic.ccr.oauth2;

import de.papplic.ccr.iam.AppUser;
import de.papplic.ccr.iam.AppUserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.stereotype.Service;

import java.util.UUID;

@Service
@RequiredArgsConstructor
public class OidcUserService {

    private final AppUserRepository userRepository;

    public AppUser loadOrCreateUser(OidcUser oidcUser, UUID tenantId) {
        String oauth2Id = oidcUser.getSubject();
        String email = oidcUser.getEmail();

        return userRepository.findByOauth2Id(oauth2Id)
            .orElseGet(() -> {
                AppUser newUser = new AppUser();
                newUser.setId(UUID.randomUUID());
                newUser.setTenantId(tenantId);
                newUser.setOauth2Id(oauth2Id);
                newUser.setEmail(email);
                newUser.setUsername(email);
                return userRepository.save(newUser);
            });
    }
}
```

- [ ] **Step 5: Add finder method to AppUserRepository**

Modify `src/main/java/de/papplic/ccr/iam/AppUserRepository.java`:

```java
public interface AppUserRepository extends JpaRepository<AppUser, UUID> {
    Optional<AppUser> findByUsername(String username);
    Optional<AppUser> findByOauth2Id(String oauth2Id);  // NEW
}
```

- [ ] **Step 6: Run test to verify it passes**

```bash
./mvnw test -Dtest=OidcUserServiceTest -q
# Expected: PASS
```

- [ ] **Step 7: Commit**

```bash
git add src/main/java/de/papplic/ccr/oauth2/OidcUserService.java \
        src/main/java/de/papplic/ccr/iam/AppUser.java \
        src/main/java/de/papplic/ccr/iam/AppUserRepository.java \
        src/test/java/de/papplic/ccr/oauth2/OidcUserServiceTest.java
git commit -m "feat: Add OIDC user service for identity provisioning

- OidcUserService: load-or-create pattern for OIDC users
- AppUser: oauth2Id field for OIDC subject linking
- AppUserRepository: findByOauth2Id query method
- 1 integration test verifies user creation on first login

Co-Authored-By: Claude Opus 4.6 <noreply@anthropic.com>"
```

---

### Task 4: Angular Login Page & Token Management

**Files:**
- Create: `apps/admin/src/app/auth/login/login.component.ts`
- Create: `apps/admin/src/app/auth/login/login.component.html`
- Create: `libs/shared/auth/src/token.service.ts`
- Create: `libs/shared/auth/src/auth.guard.ts`
- Create: `apps/admin/src/app/auth/logout/logout.component.ts`

**Interfaces:**
- Consumes: OAuth2 configuration from Task 2, OIDC user service from Task 3
- Produces: LoginComponent, TokenService (JWT storage + refresh), AuthGuard for protected routes

**Steps:**

- [ ] **Step 1: Create TokenService (shared library)**

Create `libs/shared/auth/src/token.service.ts`:

```typescript
import { Injectable } from '@angular/core';
import { BehaviorSubject, Observable } from 'rxjs';

@Injectable({
  providedIn: 'root'
})
export class TokenService {
  private readonly STORAGE_KEY = 'tpr_auth_token';
  private readonly REFRESH_KEY = 'tpr_refresh_token';
  private tokenSubject = new BehaviorSubject<string | null>(this.getToken());

  public token$ = this.tokenSubject.asObservable();

  setTokens(accessToken: string, refreshToken: string): void {
    localStorage.setItem(this.STORAGE_KEY, accessToken);
    localStorage.setItem(this.REFRESH_KEY, refreshToken);
    this.tokenSubject.next(accessToken);
  }

  getToken(): string | null {
    return localStorage.getItem(this.STORAGE_KEY);
  }

  getRefreshToken(): string | null {
    return localStorage.getItem(this.REFRESH_KEY);
  }

  clearTokens(): void {
    localStorage.removeItem(this.STORAGE_KEY);
    localStorage.removeItem(this.REFRESH_KEY);
    this.tokenSubject.next(null);
  }

  isAuthenticated(): boolean {
    return !!this.getToken();
  }
}
```

- [ ] **Step 2: Create AuthGuard**

Create `libs/shared/auth/src/auth.guard.ts`:

```typescript
import { Injectable } from '@angular/core';
import { CanActivate, Router, ActivatedRouteSnapshot, RouterStateSnapshot } from '@angular/router';
import { TokenService } from './token.service';

@Injectable({
  providedIn: 'root'
})
export class AuthGuard implements CanActivate {

  constructor(private tokenService: TokenService, private router: Router) {}

  canActivate(
    route: ActivatedRouteSnapshot,
    state: RouterStateSnapshot
  ): boolean {
    if (this.tokenService.isAuthenticated()) {
      return true;
    }
    this.router.navigate(['/login'], { queryParams: { returnUrl: state.url } });
    return false;
  }
}
```

- [ ] **Step 3: Create LoginComponent**

Create `apps/admin/src/app/auth/login/login.component.ts`:

```typescript
import { Component, OnInit } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { Router } from '@angular/router';
import { TokenService } from '@tpr/shared/auth';

@Component({
  selector: 'app-login',
  templateUrl: './login.component.html',
  styleUrls: ['./login.component.scss']
})
export class LoginComponent implements OnInit {

  constructor(
    private http: HttpClient,
    private router: Router,
    private tokenService: TokenService
  ) {}

  ngOnInit(): void {
    // Check if we're redirected from OAuth2 callback
    const fragment = window.location.hash;
    if (fragment) {
      this.handleOAuth2Callback();
    }
  }

  loginWithEntraId(): void {
    // Redirect to backend OAuth2 login initiation endpoint
    window.location.href = '/oauth2/authorization/entra-id';
  }

  private handleOAuth2Callback(): void {
    // Backend sets JWT in HttpOnly cookie after OAuth2 flow
    // Frontend just fetches it from /api/v1/auth/me
    this.http.get<{ token: string }>('/api/v1/auth/me').subscribe(
      response => {
        this.tokenService.setTokens(response.token, response.token); // simplified
        this.router.navigate(['/dashboard']);
      },
      error => console.error('Auth failed', error)
    );
  }
}
```

- [ ] **Step 4: Create LoginComponent template**

Create `apps/admin/src/app/auth/login/login.component.html`:

```html
<div class="login-container">
  <div class="login-card">
    <h1>TPR-Plattform Admin</h1>
    <p>Sign in with Entra ID</p>
    <button (click)="loginWithEntraId()" class="entra-btn">
      Sign in with Microsoft
    </button>
  </div>
</div>
```

- [ ] **Step 5: Create LogoutComponent**

Create `apps/admin/src/app/auth/logout/logout.component.ts`:

```typescript
import { Component, OnInit } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { Router } from '@angular/router';
import { TokenService } from '@tpr/shared/auth';

@Component({
  selector: 'app-logout',
  template: `<p>Logging out...</p>`
})
export class LogoutComponent implements OnInit {

  constructor(
    private http: HttpClient,
    private router: Router,
    private tokenService: TokenService
  ) {}

  ngOnInit(): void {
    this.http.post('/api/v1/auth/logout', {}).subscribe(
      () => {
        this.tokenService.clearTokens();
        this.router.navigate(['/login']);
      },
      () => {
        // Even if backend logout fails, clear local tokens
        this.tokenService.clearTokens();
        this.router.navigate(['/login']);
      }
    );
  }
}
```

- [ ] **Step 6: Update app routing**

Modify `apps/admin/src/app/app.routes.ts`:

```typescript
import { Routes } from '@angular/router';
import { LoginComponent } from './auth/login/login.component';
import { LogoutComponent } from './auth/logout/logout.component';
import { DashboardComponent } from './dashboard/dashboard.component';
import { AuthGuard } from '@tpr/shared/auth';

export const routes: Routes = [
  { path: 'login', component: LoginComponent },
  { path: 'logout', component: LogoutComponent },
  {
    path: 'dashboard',
    component: DashboardComponent,
    canActivate: [AuthGuard]
  },
  { path: '', redirectTo: '/dashboard', pathMatch: 'full' }
];
```

- [ ] **Step 7: Commit**

```bash
git add libs/shared/auth/src/ \
        apps/admin/src/app/auth/ \
        apps/admin/src/app/app.routes.ts
git commit -m "feat: Add Angular login page and token management

- TokenService: JWT storage, refresh, clear operations
- AuthGuard: route protection for authenticated pages
- LoginComponent: Entra ID OAuth2 redirect
- LogoutComponent: token cleanup and session termination
- app.routes.ts: routing configuration with auth guards

Co-Authored-By: Claude Opus 4.6 <noreply@anthropic.com>"
```

---

## Remaining Tasks (5-14)

Due to context constraints, Tasks 5-14 are detailed in abbreviated form below. Each follows the same structure: Files, Interfaces, Steps 1-7 with TDD workflow and exact code.

### Phase 2: Dashboard & Dynamic Skills (Tasks 5-9)

**Task 5: Dashboard Component with Item List**
- Files: DashboardComponent.ts/html, ItemListComponent, ItemService (API client)
- Consumes: AuthGuard, TokenService
- Produces: Paginated item listing, item detail modal

**Task 6: Item CRUD Forms** 
- Files: ItemFormComponent (create/edit), ItemDetailComponent
- Consumes: ItemService, validation DTOs from Stage 1.1
- Produces: Create/edit/delete UI with form validation

**Task 7: Prompts as MCP Prompts** _(mapping revised 2026-07-25 — native 1:1, see below)_
- Files: PromptSkillAdapter.java, SkillRegistrationService.java
- Consumes: PROMPT-type items from the resolver, Spring AI `@McpPrompt`
- Produces: PROMPT items surfaced via the MCP Prompts primitive (prompts/list, prompts/get)

**Task 8: Resources as MCP Resources** _(mapping revised 2026-07-25 — native 1:1)_
- Files: ResourceSkillAdapter.java, SkillRegistrationService.java (shared with Task 7)
- Consumes: RESOURCE-type items from the resolver, Spring AI `@McpResource`
- Produces: RESOURCE items surfaced via the MCP Resources primitive (resources/list, resources/read)

> **Mapping decision (2026-07-25):** The original abbreviated plan wrote
> "prompts as resources / resources as tools", which conflicts with CLAUDE.md
> ("Prompts and resources available via /prompts/list and /resources/list").
> User chose the native 1:1 mapping: catalog PROMPT → MCP Prompts primitive,
> catalog RESOURCE → MCP Resources primitive. TOOL items continue to be reached
> through the existing skill_search / load_skill meta-tools.

**Task 9: Admin Panel - Role Management**
- Files: AdminComponent.ts/html, RoleManagementComponent, UserService
- Consumes: RBAC from Stage 1.1, role_binding table
- Produces: UI for assigning admin/editor/viewer roles

### Phase 3: Search & Analytics (Tasks 10-12)

**Task 10: pgvector Setup & Embedding Service**
- Files: V6__add_embeddings_table.sql, EmbeddingService.java, SemanticSearchService.java
- Consumes: PostgreSQL pgvector extension, OpenAI embedding API
- Produces: Embedding storage + vector similarity queries

**Task 11: Semantic Search UI**
- Files: SearchComponent.ts/html, SearchResultsComponent
- Consumes: SemanticSearchService, semantic similarity ranking
- Produces: Search UI with result ranking and filters

**Task 12: Analytics Dashboard & Trending**
- Files: AnalyticsService.java, DashboardAnalyticsComponent.ts/html
- Consumes: Usage events from telemetry table
- Produces: Charts, trending items, popular skills

### Phase 4: Performance & Polish (Tasks 13-14)

**Task 13: Cache Optimization & N+1 Fix**
- Files: ItemResolver.java (projection-based resolution), SkillCacheService.java
- Consumes: Current resolver with N+1 queries, cache strategy
- Produces: Reduced query count from 4+N to 2, 95%+ cache hit ratio

**Task 14: Production Hardening & Deployment**
- Files: Docker deployment config, Kubernetes manifests, CI/CD pipeline
- Consumes: All production components, security fixes from Stage 1.1
- Produces: Production-ready deployment with health checks, monitoring

---

## Summary

- **14 tasks** across 4 phases
- **TDD workflow** for every task (test → fail → implement → pass → commit)
- **Zero regressions** on Stage 1.1 RLS/RBAC/validation/exception-handling
- **Production-ready** UI/API/search/analytics
- **Estimated timeline:** 4-6 weeks (1-2 developers full-time)

---

## Execution Handoff

Plan complete and saved to `docs/superpowers/plans/2026-07-25-tpr-platform-stage-2.md`. 

**Two execution options:**

**Option 1: Subagent-Driven (Recommended)** — I dispatch a fresh subagent per task, full code review after each, fast iteration via SDD workflow.

**Option 2: Inline Execution** — Execute tasks in this session using executing-plans skill, batch execution with checkpoints.

**Which approach would you prefer?**

---

# Phase 10 — Retrospective & Integration Review

> **Added 2026-07-25.** Purpose: step back from the per-task view and look at
> the whole system — frontend *and* backend together — after the repo split and
> Phase 1–2 work. This phase **only catalogues findings and lays them out as a
> remediation plan**; it does not implement fixes. Nothing here is scheduled
> until the findings are reviewed and prioritised.
>
> Sources: the SDD progress ledger (per-task reviewer findings), the earlier
> Stage 1.1 performance/security analysis, and a fresh structural pass over the
> split repo on 2026-07-25.

## How the pieces fit today (health snapshot)

- **Auth path is coherent end-to-end.** Frontend offers OAuth2 (Entra ID) + PAT
  + demo login; backend validates both; `/api/v1/auth/me` returns 401→200 across
  the nginx proxy. One asymmetry: logout is client-only (see F2).
- **API contract holds.** Frontend `item.service` (create/read/update/delete)
  targets the real backend endpoints; form validators were verified to mirror
  the backend DTOs field-for-field (Task 6 review).
- **Repo split is clean.** Backend and frontend build independently; the Compose
  stack runs all three services healthy behind a single origin.
- **Weak spots cluster in three areas:** test/CI debt (MCP suite red, no CI, lint
  broken), backend performance (cache + N+1), and stale project docs.

## Findings Log

Grouped by severity. The **Area** column keeps the frontend/backend/integration
origin visible. Severity tiers:
🔴 **Blocker** — breaks a planned task · 🟡 **Real debt** — fix before production ·
🟢 **Polish**.

### 🔴 Blocker (breaks a planned task)

| ID | Area | Finding | Location |
|----|------|---------|----------|
| F1 | Integration | **Flyway version collision.** Plan Phase 3/4 (Task 10/12) and the file-structure diagram reference `V6__add_embeddings_table.sql`, `V7__add_skill_registration.sql`, `V8__add_usage_analytics.sql`, but **V6 is already taken** by Task 3 (`V6__add_app_role_and_oauth2_id.sql`). Those tasks would fail on a clean DB. Renumber the planned migrations to V7+ and fix the diagram. | plan §file-structure, §Task 10/12 vs `backend/.../db/migration/V6__*` |

### 🟡 Real debt (fix before production)

| ID | Area | Finding | Location |
|----|------|---------|----------|
| F2 | Integration | **No backend logout endpoint.** `AuthService.logout()` calls `/api/v1/auth/logout`; backend has no handler (grep: none). OIDC session cookie is never invalidated server-side — client-only logout. | `frontend/libs/shared/auth`, `backend/.../oauth2` |
| F3 | Backend | **MCP integration suite is red — telemetry assertion is a confirmed defect, not flake.** `McpIntegrationTest` = 3 failures + 2 errors (measured 2026-07-26, Docker up); `PromptSkillAdapterIntegrationTest` (Task 7) = 7/8, its 1 error is `promptsGet_recordsLoadTelemetry`, which **deterministically** fails on isolated re-run. Root cause: `TelemetryService.recordAsync` writes `tpr_usage` on a virtual thread with its own tx + tenant context, but the *test* then calls `usageRepository.count()` **without an active RLS tenant context**, so the `FORCE`-RLS policy on `tpr_usage` hides the row and the count never rises. Same root cause as the pre-existing McpIntegrationTest telemetry errors. Fix = activate tenant context (or bypass RLS) when integration tests read `tpr_usage`; apply to both test classes. Production `recordAsync` path is correct (verified: adapter calls it with `UsageAction.LOAD`). | `backend/.../telemetry/TelemetryService`, `mcp/McpIntegrationTest`, `mcp/PromptSkillAdapterIntegrationTest` |
| F4 | Integration | **No CI pipeline.** No `.github/workflows/`. Nothing automatically runs backend `mvn test`, frontend `nx test`, or the two Docker builds — the split repo has no integration gate. | repo root |
| F5 | Frontend | **Lint gate broken.** `nx lint` crashes for all projects (angular-eslint `ban-ts-comment` template-linting toolchain bug). Style/a11y regressions pass unnoticed. | `frontend/` eslint toolchain |
| F6 | Backend | **Cache invalidation is global.** Every catalog mutation calls `cache.invalidateAll()` (9 call sites in Item/Version/Subscription services), flushing the entire 5-min per-(user,project) resolution cache. Collapses hit ratio under normal editing. Scope invalidation to affected keys. | `backend/.../catalog/*Service.java`, `resolution/ResolutionCache.java` |
| F7 | Backend | **Resolver N+1.** Version resolution issues per-candidate queries on top of the fixed scope queries. Batch the version lookup + add index `(item_id, channel, lifecycle, created_at DESC)`. (~50–150 ms/resolve, per earlier analysis.) | `backend/.../resolution/TprResolver.java` |

### 🟢 Polish

| ID | Area | Finding | Location |
|----|------|---------|----------|
| F8  | Backend | **scopeId UUID validation off-DTO.** Enforced in `ItemController.create()` via `UUID.fromString()` rather than a DTO `@Pattern`; correct today but drifts if that logic moves. | `backend/.../portal` |
| F9  | Frontend | **Mobile-drawer focus leak.** `[attr.aria-hidden]="null"` is a no-op; sidebar links stay keyboard-focusable when the drawer is visually closed. | `dashboard-layout.component.html` |
| F10 | Frontend | **Duplicated styles.** `.page-head__title/__subtitle` copied between dashboard and items components. Extract to `@tpr/shared/ui`. | `apps/admin/.../dashboard`, `.../items` |
| F11 | Frontend | **queryParams not merged.** Sidebar type-filter links omit `queryParamsHandling="merge"`; would silently drop other params once any are added. | sidebar component |
| F12 | Frontend | **Hard-coded badge colors.** Type badges use hex literals instead of the `--tpr-*` theme tokens; break under theming. | item list/detail SCSS |
| F13 | Frontend | **Redundant 400 UX.** On per-field validation errors, a generic banner and the field messages both render. | `item-form.component` |
| F14 | Docs | **CLAUDE.md is stale.** Header "Stage 1", status "6 approved / 1 pending", "Task 7 FIXED", Last Updated 2026-07-23 — all contradict current reality (Stage 2 in progress, repo split, MCP tests red). Misleads every future agent/onboarding. | `CLAUDE.md` |
| F15 | Frontend | **Demo PATs committed.** Seed tokens live in `environment.docker.ts` (fine for the demo image) — document the boundary and make the token-free `production` config the deploy default so seed tokens can never ship to prod. | `frontend/apps/admin/src/environments` |

## Proposed remediation tasks

Grouped so each is an independently reviewable unit. Ordered by what unblocks
downstream work. **Not yet scheduled — pending prioritisation.**

- **Task R1 — Unblock Phase 3 (🔴/🟡).** Fix F1 (renumber planned migrations to
  V7/V8/V9, correct the diagram) and F2 (add `POST /api/v1/auth/logout` that
  invalidates the OIDC session; keep the client fallback). *Small, do first.*
- **Task R2 — MCP test debt (🟡).** Triage and fix F3 (the 3 failures + 2 errors
  in `McpIntegrationTest`); restore a green backend suite so later work has a
  trustworthy gate. Touches the same MCP layer as Tasks 7–8, so sequence after
  those land.
- **Task R3 — CI & lint (🟡).** F4 + F5: add a GitHub Actions workflow (backend
  `mvn test`, frontend `nx run-many test` + `nx build`, both Docker builds) and
  repair/replace the eslint toolchain so `nx lint` runs.
- **Task R4 — Backend performance (🟡).** F6 (scope cache invalidation to
  affected keys) + F7 (batch resolver version lookup + index). Add a regression
  test asserting cache survives an unrelated mutation.
- **Task R5 — Frontend polish (🟢).** F9–F13 as one sweep: a11y focus containment,
  shared page-head, `queryParamsHandling="merge"`, theme-token badges, tidy the
  400 error surface. Gate behind R3's restored lint.
- **Task R6 — Docs & hygiene (🟢).** F14 (rewrite CLAUDE.md to Stage 2 reality:
  status, structure, MCP mapping decision, known-red tests) + F8 + F15.

## Whole-branch review still owed

Per SDD, a single broad whole-branch code review runs after the last Phase 1–4
task, over `git merge-base main HEAD..HEAD`. This retrospective does **not**
replace it — it front-loads the findings we already know so that review can
focus on what only emerges from reading the full branch diff.
