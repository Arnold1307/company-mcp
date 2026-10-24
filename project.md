frontend/
├── apps/admin/         Admin portal (Angular 22, standalone components, OnPush, built-in control flow)
│   └── src/app/
│       ├── pages/      login, dashboard, tokens, projects
│       ├── items/      item browser, detail, CRUD forms
│       ├── subscriptions/ subscription list
│       └── layouts/    dashboard layout (navbar with live hybrid search + sidebar)
└── libs/shared/
    ├── auth/           AuthService, AuthGuard, AuthInterceptor
    ├── api/            ItemService, VersionService, SubscriptionService, TokenService, ProjectService, SearchService
    ├── types/          TprItem, TprItemVersion, Subscription, Project, Search, Token models + canUserEditItem helper
    └── ui/             Shared UI components
```

**Key frontend routes:**

| Path | Component | Auth | Description |
|---|---|---|---|
| `/login` | LoginComponent | Public | Sign-in page (Demo accounts Alice/Bob/Carol, OAuth2, PAT) |
| `/admin` | DashboardLayout | AuthGuard | Layout shell with navbar (hybrid search) and sidebar |
| `/admin/items` | Item browser | AuthGuard | Filterable MCP items table (tools, prompts, resources) |
| `/admin/items/:id` | Item detail + versions + subscription | AuthGuard | Item inspector with RBAC-protected edit & version publishing |
| `/admin/items/new` | Create item form | AuthGuard | New skill/prompt/tool creation |
| `/admin/subscriptions` | Subscriptions list | AuthGuard | Personal skill opt-ins / opt-outs |
| `/admin/tokens` | TokensComponent | AuthGuard | PAT token generator, one-time reveal, copy & revocation |
| `/admin/projects` | ProjectsComponent | AuthGuard | Team workspaces with 1-click MCP Client Config snippets |
