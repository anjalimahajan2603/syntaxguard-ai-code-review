# SyntaxGuard — AI-Powered Code Review Tool

SyntaxGuard is an AI-powered code review tool for GitHub pull requests, built to catch **bugs, code smells and refactoring opportunities** before merge and report each one with a **structured severity level** and a **file/line reference**. Users sign in with GitHub, connect repositories, and SyntaxGuard fetches the pull request diff and analyses the added lines with a **deterministic rule engine** (security, bug-risk and maintainability rules), an **optional AI reviewer** (any OpenAI-compatible chat-completions endpoint), and a transparent **review score**. Reviews are triggered manually from the UI or automatically by **signed GitHub webhooks**.

> Status: this repository is an MVP scaffold. The backend, frontend, database schema and Docker setup are implemented and wired together; see [Project Status / Roadmap](#project-status--roadmap) for what is done and what comes next.

---

## Overview

- **GitHub OAuth sign-in** — stateless OAuth `state` (short-lived signed JWT), authorization-code exchange, GitHub profile upsert and a SyntaxGuard JWT session.
- **Repository connections** — browse the repositories the GitHub token can access, connect one (metadata persisted, webhook registered when configured) or disconnect it (webhook removed, history kept).
- **Review pipeline** — `ReviewTriggerService` resolves the pull request from GitHub, deduplicates by `(repository, prNumber, headSha)`, stores a `PENDING` review and dispatches `ReviewRunner` on a bounded async executor.
- **Rule engine** — dependency-free static analysis over the added lines of a unified diff: hard-coded secrets, dynamic code execution, SQL string concatenation, weak crypto, swallowed exceptions, debug output, unresolved TODOs, large pull requests and missing test changes.
- **Optional AI pass** — when `AI_REVIEW_ENABLED=true` and an API key is provided, the diff is sent to an OpenAI-compatible endpoint and returned findings are merged with rule findings. Any failure degrades gracefully to rule-only results.
- **Scoring & dashboard** — findings carry a severity that subtracts from 100; the dashboard aggregates review counts, average score, findings by severity/source and recent reviews.
- **Webhooks** — `POST /api/webhooks/github` verifies the `X-Hub-Signature-256` HMAC before accepting `pull_request` events (`opened`, `synchronize`, `reopened`).

---

## What SyntaxGuard catches

| Review focus | Examples detected | Structured output |
| --- | --- | --- |
| **Bugs and bug risk** | Swallowed exceptions, SQL injection through string concatenation, dynamic code execution (`eval`, `exec`, `Runtime.exec`), source changes with no tests | `ruleId`, category, `severity`, `filePath`, `lineNumber`, description, suggestion |
| **Code smells** | Debug prints left in code, unresolved `TODO`/`FIXME`/`HACK` markers, oversized pull requests, weak cryptographic primitives, hard-coded credentials | Same finding schema, ordered by severity in the review detail |
| **Refactoring suggestions** | Every finding carries a concrete next step: prepared statements/JPA parameters, structured logging, specific exceptions, stronger hashing/encryption, smaller PRs, adding tests | `suggestion` field shown next to the file/line reference |

**Severity model:** `CRITICAL`, `HIGH`, `MEDIUM`, `LOW`, `INFO`. Every line-level finding points to the **new-file line number** parsed from the unified diff hunk header, so a reviewer can jump straight to the offending change.

**Java / Spring Boot review lens:** the rule set and suggestions target common Java/Spring Boot issues — SQL built by concatenation → prepared statements or JPA parameter binding; `Runtime.getRuntime().exec(...)` → safe APIs; `System.out.println`/`printStackTrace` → SLF4J structured logging; empty `catch` blocks → log or rethrow a domain exception; weak crypto → bcrypt/argon2 for passwords, AES-GCM for symmetric encryption; hard-coded secrets → environment variables or a secrets manager.

---

## Architecture

```
                     ┌──────────────────────────────────────┐
                     │        React + TypeScript + Vite     │
                     │   (nginx in Docker, /api reverse-px) │
                     └───────┬──────────────────────┬───────┘
               GitHub OAuth  │ redirect             │ JSON /api (JWT)
                             ▼                      ▼
 ┌──────────────┐   ┌──────────────────────────────────────────────────────┐
 │  GitHub.com  │◄──│              Spring Boot 3.4 · Java 21 · :8080       │
 │  OAuth + API │   │                                                      │
 │  + Webhooks  │──►│  JwtAuthenticationFilter → SecurityConfig            │
 └──────────────┘   │                                                      │
   ▲  ▲   ▲         │  AuthController  RepositoryController  ReviewController│
   │  │   │         │  DashboardController  WebhookController               │
   │  │   │         │        │                 │                 │         │
   │  │   │         │  GitHubOAuthService  RepositoryService  ReviewService │
   │  │   │         │        │                 │                 │         │
   │  │   │         │        ▼                 ▼                 ▼         │
   │  │   │         │  GitHubApiClient  ReviewTriggerService  ReviewRunner  │
   │  │   │         │  (RestClient)      (dedupe by headSha)  (@Async pool) │
   │  │   │         │                          │                 │         │
   │  │   │         │                          ▼                 ▼         │
   │  │   │         │                    ReviewRuleEngine   AiReviewService │
   │  │   │         │                    (deterministic)    (env-gated,    │
   │  │   │         │                     + ReviewScoring   graceful fall- │
   │  │   │         │                                       back)          │
   │  │   │         │  WebhookService (HMAC-SHA256 verify) ──► trigger      │
   │  │   │         └──────────────────────────┬───────────────────────────┘
   │  │   │                                    │ Flyway + JPA
   │  │   │                                    ▼
   │  │   │                          ┌──────────────────────┐
   │  │   └── webhook callbacks ─────│   PostgreSQL 16      │
   │  └────── diff / PR / user ─────│  users, repository_  │
   └───────── token exchange ───────│  connections, pull_  │
                                    │  request_reviews,    │
                                    │  review_findings     │
                                    └──────────────────────┘
```

### Review flow

1. A manual trigger (`POST /api/repositories/{id}/reviews { "prNumber": 12 }`) or a verified webhook calls `ReviewTriggerService`.
2. The pull request is loaded from GitHub; if a `PENDING` or `COMPLETED` review already exists for the same `headSha`, it is returned (webhook retries/force-pushes are handled cleanly).
3. A `PENDING` `PullRequestReview` row is created and `ReviewRunner.runAsync` is dispatched on the `reviewExecutor` pool (core/max/queue configurable).
4. The runner fetches the diff (`Accept: application/vnd.github.v3.diff`), runs `ReviewRuleEngine.analyze(diff)` and `AiReviewService.review(diff, prTitle)`, computes the score and summary with `ReviewScoring`, and saves the review as `COMPLETED` with its findings.
5. Any exception marks the review `FAILED` with the reason, so the UI can surface it. The detail page polls while a review is `PENDING`.

### Scoring

Start at 100 and subtract per finding severity: `CRITICAL -25`, `HIGH -15`, `MEDIUM -8`, `LOW -3`, `INFO 0`; clamped to `[0, 100]`.

---

## Key Engineering Features

| Feature | How it is implemented |
| --- | --- |
| **GitHub OAuth** | `GitHubOAuthService` builds the authorize URL with a signed, expiring `state` token (`JwtService.generateStateToken`) and validates it on callback. The callback exchanges the code, upserts the GitHub user and redirects to the frontend with a SyntaxGuard JWT. |
| **GitHub integration** | `GitHubApiClient` (Spring `RestClient`) wraps token exchange, user profile, repository listing, open pull requests, diff retrieval and webhook create/delete. Upstream errors are mapped to HTTP 502 with helpful messages. |
| **Webhook security** | `WebhookService` computes HMAC-SHA256 over the raw request body and compares it with `X-Hub-Signature-256` using a constant-time comparison. Missing `GITHUB_WEBHOOK_SECRET` → 503; bad signature → 401. Supports `ping` and filters `pull_request` actions. |
| **Async review pipeline** | `@Async("reviewExecutor")` with a bounded `ThreadPoolTaskExecutor`; triggers return `202 Accepted` immediately. Review state transitions are persisted (`PENDING` → `COMPLETED` / `FAILED`). |
| **Deterministic analysis** | `ReviewRuleEngine` parses unified diffs hunk by hunk tracking new-file line numbers, skips comment lines for executable rules, masks detected AWS keys in snippets, caps findings per rule, and emits PR-level findings (`PR_TOO_LARGE`, `TESTS_MISSING`, `EMPTY_DIFF`). |
| **Optional AI reviewer** | `AiReviewService` posts a strict JSON-prompt to an OpenAI-compatible endpoint with connect/read timeouts, truncates very large diffs, parses and normalises findings, caps them, and silently falls back to `[]` on any failure. |
| **Multi-tenant ownership** | Every repository, review and finding lookup is scoped by the authenticated user (`findByIdAndUserId`, `findByRepositoryUserId…`); users can only see their own connections, pulls and reviews. |
| **Stateless auth** | JWT (HS256, JJWT 0.12) with the user UUID as subject; the OAuth `state` token uses a reserved subject so it can never be used as an API bearer token. |
| **Schema management** | Flyway `V1__init.sql`; Hibernate runs with `ddl-auto: validate` and `open-in-view: false`; all lazy-loaded response assembly happens inside `@Transactional` service methods. |
| **Security hygiene** | GitHub access tokens and AI keys are never returned to the frontend; no secrets in the repo (`.env` git-ignored, `.env.example` documented); JWT secret must be ≥ 32 bytes or startup fails fast. |

---

## Rule Engine Rules

| Rule ID | Severity | Category | Detects |
| --- | --- | --- | --- |
| `SECRET_HARDCODED` | CRITICAL | SECURITY | AWS access key format (`AKIA…`) or literal assignment to `api_key`/`secret`/`password`/`token`-like names (placeholders and env lookups ignored) |
| `DANGEROUS_EXEC` | HIGH | SECURITY | `eval(`, `exec(`, `new Function(`, `Runtime.getRuntime().exec(` |
| `SQL_INJECTION_RISK` | HIGH | SECURITY | SQL string literals concatenated with `+` or query/statement calls built with `+` |
| `WEAK_CRYPTO` | MEDIUM | SECURITY | MD5 / SHA-1 / DES / RC4 / ECB mode |
| `SWALLOWED_EXCEPTION` | MEDIUM | BUG_RISK | Empty `catch (...) { }` blocks |
| `TODO_FIXME` | LOW | MAINTAINABILITY | Added `TODO`, `FIXME`, `HACK` markers |
| `DEBUG_STATEMENT` | LOW | MAINTAINABILITY | `console.log(`, `System.out.println(`, `printStackTrace(` |
| `PR_TOO_LARGE` | LOW | MAINTAINABILITY | More than 15 changed files |
| `TESTS_MISSING` | LOW | TESTING | Source files changed without test files |
| `EMPTY_DIFF` | INFO | MAINTAINABILITY | Blank/hidden diff |

---

## Tech Stack

**Frontend:** React 18, TypeScript 5, Vite 6, React Router 6, Axios, plain CSS — served by nginx in Docker with `/api` reverse proxy.
**Backend:** Java 21, Spring Boot 3.4 (Web, Security, Data JPA, Validation, Actuator), JJWT 0.12, Flyway, Maven.
**Data:** PostgreSQL 16.
**External:** GitHub REST API (OAuth, repositories, pull requests, webhooks), optional OpenAI-compatible LLM endpoint.
**Infra:** Docker multi-stage builds, Docker Compose.

---

## Project Structure

```
syntaxguard-ai-code-review/
├── backend/
│   ├── pom.xml
│   ├── Dockerfile
│   └── src/
│       ├── main/java/com/syntaxguard/review/
│       │   ├── config/        AppProperties, AsyncConfig, SecurityConfig
│       │   ├── domain/        AppUser, RepositoryConnection, PullRequestReview, ReviewFinding, enums
│       │   ├── dto/           request/response records with Bean Validation
│       │   ├── exception/     ApiException hierarchy
│       │   ├── github/        GitHubApiClient + GitHub API records
│       │   ├── repository/    Spring Data JPA repositories
│       │   ├── security/      JwtService, JwtAuthenticationFilter, AuthUser, AppUserDetailsService
│       │   ├── service/       GitHubOAuthService, RepositoryService, ReviewTriggerService, ReviewRunner,
│       │   │                  ReviewService, ReviewRuleEngine, ReviewScoring, AiReviewService, WebhookService
│       │   └── web/           AuthController, RepositoryController, ReviewController, DashboardController,
│       │                      WebhookController, GlobalExceptionHandler
│       ├── main/resources/    application.yml, db/migration/V1__init.sql
│       └── test/java/         ReviewRuleEngineTest (+ scoring tests)
├── frontend/
│   ├── Dockerfile, nginx.conf, vite.config.ts, tsconfig.json, index.html
│   └── src/
│       ├── api/               axios client with JWT interceptor
│       ├── auth/              AuthContext
│       ├── components/        Layout, ProtectedRoute, Badges
│       ├── pages/             Login, AuthCallback, Dashboard, Repositories, PullRequests, Reviews, ReviewDetail
│       ├── types.ts           shared API types
│       └── App.tsx, main.tsx, styles.css
├── docker-compose.yml
├── .env.example
└── .gitignore
```

---

## Local Setup

### Prerequisites

- Java 21, Maven 3.9+
- Node.js 20+ and npm
- PostgreSQL 16 (or just Docker for the database)
- A GitHub OAuth App (https://github.com/settings/developers) with:
  - **Homepage URL:** `http://localhost:5173`
  - **Authorization callback URL:** `http://localhost:8080/api/auth/github/callback`

### 1. Configure environment

```bash
cp .env.example .env
# edit .env: set POSTGRES_PASSWORD, JWT_SECRET (e.g. openssl rand -base64 48),
# GITHUB_CLIENT_ID and GITHUB_CLIENT_SECRET
# and set FRONTEND_URL=http://localhost:5173 (local dev) 
```

When running the backend on your host (outside Docker), export the datasource and app variables (`.env` is read by Docker Compose, not by Spring Boot directly):

```bash
export SPRING_DATASOURCE_URL=jdbc:postgresql://localhost:5432/syntaxguard
export SPRING_DATASOURCE_USERNAME=syntaxguard
export SPRING_DATASOURCE_PASSWORD=<same as POSTGRES_PASSWORD>
export JWT_SECRET=<same as in .env>
export GITHUB_CLIENT_ID=<from GitHub OAuth App>
export GITHUB_CLIENT_SECRET=<from GitHub OAuth App>
export GITHUB_OAUTH_REDIRECT_URI=http://localhost:8080/api/auth/github/callback
export FRONTEND_URL=http://localhost:5173
```

(On Windows PowerShell use `$env:NAME="value"`; variables can also come from your IDE run configuration.)

### 2. Start PostgreSQL

```bash
docker compose up -d postgres
```

### 3. Run the backend

```bash
cd backend
mvn spring-boot:run
# Flyway applies V1__init.sql on startup; API on http://localhost:8080
```

Run the unit tests with `mvn test`.

### 4. Run the frontend

```bash
cd frontend
npm install
npm run dev
# http://localhost:5173 — Vite proxies /api to http://localhost:8080
```

### 5. Try it out

1. Open `http://localhost:5173` and click **Continue with GitHub**.
2. On **Repositories**, click **Browse GitHub repositories** and connect one of your repositories.
3. Open **View open pull requests** and click **Run review** on a pull request.
4. The review detail page polls until the review completes and then lists findings with severity, source (`RULE` / `AI`), file/line, description and suggested fix.
5. Try an idempotent re-run: clicking **Run review** again for the same head commit returns the existing completed review instead of analysing twice.

### 6. Automatic reviews via webhooks

1. Expose your local backend to the internet (for example `ngrok http 8080` or a smee.io channel).
2. In `.env`, set `GITHUB_WEBHOOK_URL=https://<public-host>/api/webhooks/github` and a random `GITHUB_WEBHOOK_SECRET`.
3. Restart the backend. Webhooks are registered automatically when you connect a repository (`webhookEnabled: true` appears on the repository card). If registration fails, the connection still succeeds with webhooks disabled.
4. Open or push a commit to a pull request in a connected repository — a `PENDING` review appears automatically in the **Reviews** list.

You can also send a test delivery from the GitHub repository's webhook settings; a `ping` event returns `{"message":"pong"}`.

### 7. Enable the AI reviewer (optional)

Set in `.env` (or your environment):

```bash
AI_REVIEW_ENABLED=true
AI_API_URL=https://api.openai.com/v1/chat/completions   # or any OpenAI-compatible endpoint
AI_API_KEY=<your key>
AI_MODEL=gpt-4o-mini
```

Without these values the platform runs rule-based reviews only. If the AI call fails, the review still completes with rule findings.

---

## Docker Run (everything)

```bash
cp .env.example .env    # set POSTGRES_PASSWORD, JWT_SECRET, GITHUB_CLIENT_ID, GITHUB_CLIENT_SECRET
# For GitHub OAuth in Docker, register this callback URL in your GitHub OAuth App:
#   http://localhost:8080/api/auth/github/callback
docker compose up --build
```

| Service | URL |
| --- | --- |
| Frontend (nginx → backend proxy) | http://localhost:3000 |
| Backend API | http://localhost:8080 |
| Health check | http://localhost:8080/actuator/health |
| PostgreSQL | localhost:5432 |

Stop with `docker compose down` (add `-v` to remove volumes).

> Note: the compose defaults set `FRONTEND_URL=http://localhost:3000`, so the OAuth callback redirects the browser to the nginx-served frontend. The GitHub OAuth App's callback URL is still the backend URL (`http://localhost:8080/api/auth/github/callback`).

---

## API Reference (summary)

| Method | Path | Auth | Description |
| --- | --- | --- | --- |
| GET | `/api/auth/github/login` | public | Returns `{ authorizeUrl }` for the GitHub OAuth consent screen |
| GET | `/api/auth/github/callback` | public | OAuth callback; redirects to `FRONTEND_URL/auth/callback?token=<jwt>` or `/login?error=…` |
| GET | `/api/auth/me` | user | Current user profile |
| GET | `/api/repositories` | user | Connected repositories |
| POST | `/api/repositories` | user | Connect `{ "owner": "...", "name": "..." }` (registers a webhook if configured) |
| DELETE | `/api/repositories/{id}` | user | Disconnect (deactivates, removes webhook) |
| GET | `/api/repositories/github/available` | user | Repositories visible to the GitHub token with a `connected` flag |
| GET | `/api/repositories/{id}/pulls` | user | Open pull requests from GitHub for a connected repository |
| POST | `/api/repositories/{id}/reviews` | user | Queue a review `{ "prNumber": 12 }` → `202 Accepted` with review summary |
| GET | `/api/reviews?repositoryId=&limit=50` | user | Review summaries for the user (optionally filtered by repository) |
| GET | `/api/reviews/{reviewId}` | user | Full review with ordered findings |
| GET | `/api/dashboard` | user | Aggregate stats, findings by severity/source, recent reviews |
| POST | `/api/webhooks/github` | HMAC signature | GitHub webhook receiver (returns `202` with a message) |

Error responses are JSON: `{ "error": "...", "status": 422, "timestamp": "..." }` (validation errors add `fieldErrors`).

---

## Configuration Reference

All configuration is environment-driven (see `.env.example` and `backend/src/main/resources/application.yml`).

| Variable | Required | Default | Purpose |
| --- | --- | --- | --- |
| `POSTGRES_DB` / `POSTGRES_USER` / `POSTGRES_PASSWORD` | yes (password) | `syntaxguard` / `syntaxguard` / — | Database credentials (Compose) |
| `SPRING_DATASOURCE_URL` / `SPRING_DATASOURCE_USERNAME` / `SPRING_DATASOURCE_PASSWORD` | local runs | `jdbc:postgresql://localhost:5432/syntaxguard` / `syntaxguard` / — | Datasource overrides |
| `JWT_SECRET` | yes | — | HS256 key, at least 32 bytes |
| `JWT_EXPIRATION_MS` | no | `86400000` | Session token lifetime (24 h) |
| `GITHUB_CLIENT_ID` / `GITHUB_CLIENT_SECRET` | yes | — | GitHub OAuth App credentials |
| `GITHUB_OAUTH_REDIRECT_URI` | no | `http://localhost:8080/api/auth/github/callback` | Must match the OAuth App callback URL |
| `GITHUB_API_BASE_URL` | no | `https://api.github.com` | GitHub REST base URL |
| `GITHUB_WEBHOOK_URL` | no | blank | Public URL of `/api/webhooks/github`; blank disables automatic webhook registration |
| `GITHUB_WEBHOOK_SECRET` | no | blank | HMAC secret; required for the webhook endpoint to accept deliveries |
| `AI_REVIEW_ENABLED` | no | `false` | Enables the optional AI review pass |
| `AI_API_URL` | no | `https://api.openai.com/v1/chat/completions` | OpenAI-compatible chat-completions endpoint |
| `AI_API_KEY` | no | blank | API key for the AI provider (blank disables AI even if enabled) |
| `AI_MODEL` | no | `gpt-4o-mini` | Model name |
| `AI_TIMEOUT_SECONDS` | no | `30` | Read timeout for the AI call (min 5) |
| `FRONTEND_URL` | no | `http://localhost:5173` | Base URL used for OAuth redirects (compose default `http://localhost:3000`) |
| `CORS_ALLOWED_ORIGINS` | no | `http://localhost:5173` | Comma-separated allowed origins (compose default adds `:3000`) |
| `REVIEW_ASYNC_CORE_POOL_SIZE` / `REVIEW_ASYNC_MAX_POOL_SIZE` / `REVIEW_ASYNC_QUEUE_CAPACITY` | no | `2` / `4` / `50` | Async review executor sizing |
| `SERVER_PORT` | no | `8080` | Backend HTTP port |
| `VITE_API_URL` | no | `/api` | Frontend API base URL |

---

## Project Status / Roadmap

### Completed (this scaffold)

- [x] Spring Boot 3.4 / Java 21 backend, Flyway schema, JPA entities and repositories
- [x] GitHub OAuth login with signed state parameter and JWT session tokens
- [x] Repository connection management (browse, connect, disconnect) with automatic webhook registration
- [x] Manual review trigger (202 Accepted) and signature-verified GitHub webhook trigger
- [x] Async review pipeline with deduplication by head commit and persisted status transitions
- [x] Deterministic rule engine (10 rules) with diff parsing, line tracking, snippet masking and scoring
- [x] Optional AI review via any OpenAI-compatible endpoint with graceful fallback
- [x] Review history, filtered review list, review detail with findings, and dashboard aggregates
- [x] React + TypeScript + Vite frontend covering login, callback, dashboard, repositories, pull requests, reviews and review detail
- [x] Docker Compose stack (PostgreSQL, backend, nginx-served frontend) and `.env.example`
- [x] Backend unit tests for the rule engine and scoring (`ReviewRuleEngineTest`)
- [x] Frontend production build verified (`tsc --noEmit && vite build`)
- [ ] **Not verified in this environment:** Docker image builds and a live end-to-end run against GitHub have not been executed here. Verified locally: `mvn package` (9 rule-engine tests pass) and `npm run build` (`tsc --noEmit && vite build`).

### Planned / Next

- [ ] Integration tests with Testcontainers and a mocked GitHub API (WireMock) for OAuth, webhook verification and the review pipeline
- [ ] Post review findings back to GitHub as PR review comments (inline comments + summary review)
- [ ] Pagination and server-side filtering for reviews, with configurable rule thresholds via properties
- [ ] Re-run / cancel review actions, review history timeline per pull request, and a retry policy for failed reviews
- [ ] Repository settings (enable/disable rules, ignore paths such as lockfiles and generated code)
- [ ] Encrypt GitHub access tokens at rest and support token refresh/revocation
- [ ] Rate limiting on login, review triggers and webhook endpoints; webhook delivery idempotency table
- [ ] Team/organisation accounts with roles and shared repository connections
- [ ] Frontend component tests (Vitest + Testing Library) and Playwright end-to-end smoke test
- [ ] OpenAPI/Swagger documentation and CI workflow (build, test, frontend build)
- [ ] Observability: Micrometer metrics for review duration/failure rate, structured logs
