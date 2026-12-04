# Stage 1: Accounts, Lock-down and Honesty Fixes

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Add accounts and roles, close the open endpoints and data exposure, and stop the app presenting unverified information as fact.

**Architecture:** A new `domain/account` module in the Spring Boot app holds users and opaque bearer tokens. Spring Security denies by default and lists every public route. The frontend gains a sign-in panel and a single API address setting.

**Tech Stack:** Java 21, Spring Boot 3.5, Spring Security, PostgreSQL 16, Flyway, Testcontainers, React 19, Vite.

**Spec:** `docs/superpowers/specs/2026-12-04-citizen-reporting-design.md`

This is the first of six plans, one per build stage in section 13 of the spec. Later plans are written after the stage before them is done.

## Global Constraints

- Backend: `C:\Users\Shresth\IdeaProjects\civicos`. Frontend: `C:\Users\Shresth\IdeaProjects\the-civic-record`.
- Work on branch `feature/citizen-reporting` in both repositories. Never push `main` (it triggers deployment). Push nothing without the user asking.
- New Flyway migrations start at `V31`. Never edit an applied migration.
- Backend test command (Docker Desktop running): `JAVA_HOME="/c/Program Files/Eclipse Adoptium/jdk-21.0.11.10-hotspot" ./gradlew test` (Git Bash).
- Roles are exactly `CITIZEN`, `OFFICER`, `ADMIN`. Registration always creates `CITIZEN`.
- All JSON responses use the existing `ApiResponse` envelope, including 401, 403 and 429.
- No secrets or passwords in committed files. No fabricated real people or partnerships.
- Demo notice, verbatim: "This is a demonstration project. Reports do not reach any government body. Do not enter sensitive information."
- Frontend files touched by this plan must pass `npx eslint <file>`.
- Commit messages end with `Co-Authored-By: Claude Sonnet 5.5 <noreply@anthropic.com>`.

## Review Focus

1. Same email with different case or spaces: treated as one account (409). Task 2.
2. Password over 72 bytes, including multi-byte characters: 400, not 500. Task 2.
3. Stale or garbage token on a public page: the page still works. Task 3.
4. Browser preflight from the allowed origin to a protected route succeeds; other origins get no CORS header. Task 3.
5. Two registrations of one email at once: one 201 and one 409, never 500. Task 2.

---

### Task 1: Branch and a reliable test baseline

**Files:**
- Modify: `src/test/resources/application-test.yaml`

Two search tests fail when Ollama runs locally: semantic search queries a missing column, and the request returns 500. The spec leaves that bug as a follow-up, so tests must not depend on Ollama.

- [ ] **Step 1:** `git checkout -b feature/citizen-reporting` in both repositories.
- [ ] **Step 2:** Run the tests. Expected with Ollama running: `17 tests completed, 2 failed`.
- [ ] **Step 3:** Add `ollama.url: http://localhost:1` to the test configuration.
- [ ] **Step 4:** Run the tests. Expected: `BUILD SUCCESSFUL`.
- [ ] **Step 5:** Commit the config together with the spec and this plan: `test: make tests independent of a local Ollama; add stage 1 design and plan`.

### Task 2: Accounts and sign-in

**Files:**
- Create: `src/main/resources/db/migration/V31__create_accounts.sql`
- Create: `src/main/java/com/civicos/platform/domain/account/domain/{User,Role,AuthToken,UserRepository,AuthTokenRepository}.java`
- Create: `.../domain/account/application/{AccountService,AuthUser,RegisterRequest,LoginRequest,LoginResponse,UserResponse}.java`
- Create: `.../domain/account/api/AuthController.java`
- Modify: `.../common/exception/ErrorCode.java`, `src/main/resources/application.yaml`
- Test: `src/test/java/com/civicos/platform/domain/account/AuthApiTest.java`

**Interfaces:**
- Produces:
  - `enum Role { CITIZEN, OFFICER, ADMIN }`
  - `record AuthUser(Long id, String email, Role role, Long departmentId)`
  - `AccountService`: `UserResponse register(RegisterRequest)`, `UserResponse create(String email, String password, String displayName, Role role, Long departmentId)`, `LoginResponse login(LoginRequest)`, `void logout(String rawToken)`, `Optional<AuthUser> authenticate(String rawToken)`
  - `RegisterRequest(String email, String password, String displayName)`, `LoginRequest(String email, String password)`
  - `UserResponse(Long id, String email, String displayName, String role)`, `LoginResponse(String token, Instant expiresAt, UserResponse user)`
  - `POST /api/v1/auth/register` (201), `POST /api/v1/auth/login` (200)
  - Error codes `EMAIL_ALREADY_REGISTERED` (409), `INVALID_CREDENTIALS` (401)

**Values:**
- `users`: id, email VARCHAR(255) UNIQUE, password_hash, display_name VARCHAR(100), role with CHECK, department_id nullable FK, created_at.
- `auth_tokens`: id, user_id FK, token_hash CHAR(64) UNIQUE, expires_at, revoked_at nullable, created_at.
- Email is trimmed and lower-cased before storing and lookup. Password: at least 10 characters, at most 72 UTF-8 bytes. BCrypt.
- Token: 32 `SecureRandom` bytes, base64url. Store SHA-256 hex only. Lifetime `civicos.auth.token-ttl`, default `PT12H`.
- Unknown email and wrong password give the same `INVALID_CREDENTIALS` response.

- [ ] **Step 1: Write failing tests** in `AuthApiTest` (extends `AbstractIntegrationTest`, uses `WebTestClient`):
  - `register_createsCitizen`: 201, `$.data.role` = `CITIZEN`, no `passwordHash` field; a request body containing `"role":"ADMIN"` still yields `CITIZEN`.
  - `register_sameEmailDifferentCase_conflicts`: `a@x.test` then ` A@X.TEST ` gives 409 `EMAIL_ALREADY_REGISTERED`.
  - `register_concurrentSameEmail_oneWins`: two parallel requests give statuses exactly {201, 409}.
  - `register_passwordLimits`: 9 characters gives 400; 25 repetitions of `क` (75 bytes) gives 400.
  - `login_returnsToken_andStoresOnlyHash`: 200, non-blank token, no `auth_tokens.token_hash` equals it.
  - `login_wrongPasswordAndUnknownEmail_sameResponse`: both 401 `INVALID_CREDENTIALS`.
  - `authenticate_rejectsExpiredAndRevoked`: after setting `expires_at` in the past, and separately after `logout`, `authenticate` is empty.
- [ ] **Step 2:** Run `./gradlew test --tests '*AuthApiTest'`. Expected: compilation failure (classes missing).
- [ ] **Step 3:** Implement. Concurrent duplicates are caught from the unique constraint (`DataIntegrityViolationException`).
- [ ] **Step 4:** Run the same command. Expected: PASS.
- [ ] **Step 5:** Commit `feat: add accounts with hashed bearer tokens`.

### Task 3: Deny-by-default security

**Files:**
- Create: `.../common/security/{TokenAuthenticationFilter,SecurityErrorWriter}.java`
- Modify: `.../config/SecurityConfig.java`, `.../PlatformApplication.java`, `.../domain/account/api/AuthController.java`, `.../domain/health/HealthController.java`, `application.yaml`
- Delete: `.../config/CorsConfig.java`, all of `.../domain/complaint/`
- Modify: `src/test/java/com/civicos/platform/AbstractIntegrationTest.java`
- Test: `.../platform/security/AccessRulesTest.java`

**Interfaces:**
- Consumes: `AccountService.authenticate`, `AuthUser`.
- Produces: the authenticated principal is `AuthUser` (`@AuthenticationPrincipal AuthUser`) with authority `ROLE_<role>`; `GET /api/v1/auth/me` (200 `UserResponse`); `POST /api/v1/auth/logout` (204); test helper `protected String tokenFor(Role role)` in `AbstractIntegrationTest`; error codes `UNAUTHENTICATED` (401), `FORBIDDEN` (403).

**Access rules** (anything not listed is `denyAll`):

| Access | Routes |
|---|---|
| Public GET | `/api/v1/status`, `/api/v1/incidents/**`, `/api/v1/departments/**`, `/api/v1/news/latest`, `/api/v1/news/edition/today`, `/api/v1/projects/**`, `/api/v1/fiscal-health/**`, `/actuator/health/**`, `/actuator/info`, Swagger and `/v3/api-docs/**` |
| Public POST | `/api/v1/auth/register`, `/api/v1/auth/login`, `/api/v1/rti/generate` |
| Signed in | `GET /api/v1/auth/me`, `POST /api/v1/auth/logout` |
| ADMIN | `POST /api/v1/news/fetch`, `POST /api/v1/news/edition/generate`, `/api/v1/admin/**`, other `/actuator/**` |
| Also open | `/error` |

- Sessions stateless, CSRF disabled (no cookies).
- CORS moves into the security chain. Origins come from `civicos.cors.allowed-origins`, default `http://localhost:5173`.
- Exclude `UserDetailsServiceAutoConfiguration` so no default password is generated.
- Remove `/api/v1/status/error-test`. The old `complaints` table stays.

- [ ] **Step 1: Write failing tests** in `AccessRulesTest`:
  - `publicReads_workAnonymously`: each public GET above (one concrete URL each) returns 200.
  - `publicReads_workWithGarbageToken`: `Authorization: Bearer nonsense` on `/api/v1/projects` returns 200.
  - `adminRoutes_enforced`: for `POST /api/v1/news/edition/generate`, `DELETE /api/v1/admin/cache`, `GET /actuator/metrics`: anonymous 401, citizen 403, officer 403; for the cache route admin gets 200.
  - `removedRoutes_neverServe`: `/api/v1/complaints/status/SUBMITTED` and `/api/v1/status/error-test` give 401 anonymously and 403 as admin.
  - `meAndLogout`: `me` returns the user; after logout the same token gets 401 `UNAUTHENTICATED`.
  - `cors_preflight`: `OPTIONS /api/v1/auth/me` from `http://localhost:5173` returns 200 with `Access-Control-Allow-Origin`; from `https://evil.example` there is no such header.
- [ ] **Step 2:** Run `./gradlew test --tests '*AccessRulesTest'`. Expected: FAIL (admin routes currently return 200 anonymously).
- [ ] **Step 3:** Implement. 401 and 403 are written by `SecurityErrorWriter` as `ApiResponse` failures.
- [ ] **Step 4:** Run the full test command. Expected: `BUILD SUCCESSFUL`.
- [ ] **Step 5:** Commit `feat!: deny by default and remove open complaint endpoints`.

### Task 4: Officer accounts, demo admin and rate limits

**Files:**
- Create: `.../domain/account/api/AdminAccountController.java`, `.../domain/account/application/{CreateOfficerRequest,DemoAccountSeeder}.java`
- Create: `.../common/security/{RateLimiter,RateLimitFilter}.java`
- Modify: `application.yaml`, `src/test/resources/application-test.yaml`, `ErrorCode.java`, `docker-compose.yml` only if needed for env pass-through
- Test: `.../domain/account/{OfficerAccountTest,DemoAccountSeederTest}.java`, `.../security/RateLimitTest.java`

**Interfaces:**
- Consumes: `AccountService.create`, `tokenFor`.
- Produces: `POST /api/v1/admin/officers` with `CreateOfficerRequest(String email, String password, String displayName, String departmentCode)` returning 201 `UserResponse`; `boolean RateLimiter.tryAcquire(String key, int limitPerMinute)`; error code `RATE_LIMITED` (429).

**Values:**
- Seeder creates `admin@demo.civicos.test`, display name `Demo Admin`, only when `civicos.demo.admin-password` (env `CIVICOS_DEMO_ADMIN_PASSWORD`) is non-blank and the account is absent. The demo officer is seeded in stage 3, with the demo departments.
- Limits per client address per minute: login 10, register 5, RTI 5. Configurable under `civicos.rate-limit.*`; test config sets 1000.
- Set `server.forward-headers-strategy: native` so the address is right behind a proxy.

- [ ] **Step 1: Write failing tests:**
  - `admin_createsOfficer`: 201, role `OFFICER`, officer can log in; unknown department gives 404 `DEPARTMENT_NOT_FOUND`; citizen gets 403.
  - `seeder_withoutPassword_createsNothing`; `seeder_runTwice_createsOneAdmin`.
  - `login_eleventhAttempt_isLimited` (class sets the limit to 10): attempts 1 to 10 give 401, the 11th 429 `RATE_LIMITED`.
- [ ] **Step 2:** Run these tests. Expected: FAIL.
- [ ] **Step 3:** Implement. In-memory fixed one-minute window; drop old windows so the map cannot grow without limit.
- [ ] **Step 4:** Run the full test command. Expected: `BUILD SUCCESSFUL`.
- [ ] **Step 5:** Commit `feat: officer accounts, demo admin and rate limits`.

### Task 5: Honesty fixes in the backend

**Files:**
- Create: `src/main/resources/db/migration/V32__mark_officials_unverified.sql`
- Modify: `.../domain/official/domain/{Official,OfficialPostingRepository}.java`, `.../domain/news/application/DailyEditionService.java`
- Test: `OfficialControllerTest.java`, `DailyEditionServiceTest.java`, new `.../domain/rti/RtiDraftTest.java`

**Interfaces:**
- Produces: `officials.verified BOOLEAN NOT NULL DEFAULT FALSE`. Every public officials result (current, as-of, history, search) includes verified officials only.

- [ ] **Step 1: Write failing tests:**
  - Replace `getOfficials_ntaDepartment_returnsCurrentOfficial` with `getOfficials_unverified_areHidden`: `$.data` is empty, and `/officials/history` is empty too.
  - `getOfficials_verified_areShown`: set `verified=true` by SQL for `OFF_NTA_DG_001`, clear caches, expect one result; reset afterwards.
  - `rtiDraft_usesGenericOfficer`: for `NTA_CENTRAL` + `EXAM_IRREGULARITY`, `pioName` = `Public Information Officer` and the response does not contain `Kharola`.
  - `generateDailyEdition_firstWordNeverGuesses`: headline `Antarctic mission returns home` produces a story with no `accountableDepartment` (guards `nta` matching inside a word).
- [ ] **Step 2:** Run the tests. Expected: the new ones FAIL.
- [ ] **Step 3:** Implement. Headline keywords match whole words, optionally plural; `extractSearchQuery` returns `Optional<String>` and has no first-word fallback.
- [ ] **Step 4:** Run the full test command. Expected: `BUILD SUCCESSFUL`.
- [ ] **Step 5:** Commit `fix: hide unverified officials and stop guessing departments for news`.

### Task 6: Frontend sign-in and clean-up

**Files (in `the-civic-record/src`):**
- Create: `config.js`, `api.js`, `auth/AuthContext.jsx`, `auth/useAuth.js`, `components/AuthModal.jsx`; and `../.env.example`
- Modify: `main.jsx`, `App.jsx`, `components/{Hero,AccountabilitySearch,RtiModal,ProjectTracker,StateFinancialHealth,Ticker,CivicFeed}.jsx`
- Delete: `components/{ComplaintSubmissionForm,ComplaintTracker}.jsx`, `components/RtiDraftModal.jsx` (empty)

**Interfaces:**
- Consumes: the auth endpoints from Tasks 2 and 3.
- Produces: `export const API_BASE = import.meta.env.VITE_API_BASE || 'http://localhost:8080'`; `apiFetch(path, { method, body, token })` resolving to `data` or throwing `ApiError { status, code, message }`; `useAuth()` returning `{ user, token, register, login, logout }`.

- [ ] **Step 1:** Add `config.js`, `api.js` and replace every hardcoded backend address. Verify: searching `src` for `onrender.com` finds nothing.
- [ ] **Step 2:** Add auth context and modal. Token kept in `sessionStorage`; on load call `me`, and on 401 clear it. The modal shows the demo notice and, on 429 or 409, the server's message. The top strip shows "Sign in", or the name and "Sign out".
- [ ] **Step 3:** Remove "Refresh Edition", "Track Complaint", "File complaint" and the two complaint components. The reporting screens arrive in stage 2.
- [ ] **Step 4:** Where no verified officer exists show `Officer name not verified` (accountability card and RTI modal). Add to fiscal and project sections: `Figures are entered by hand and have not been verified.`
- [ ] **Step 5:** Run `npm run build` (expected: `built in`) and `npx eslint` on every touched file (expected: no output).
- [ ] **Step 6:** With Compose services, the backend and `npm run dev` running, check in a browser: register, sign out, sign in, reload stays signed in, search still works, RTI draft generates, no console errors.
- [ ] **Step 7:** Commit `feat: sign-in panel, single API address and honest labels`.

### Task 7: Setup notes

**Files:**
- Modify: `civicos/README.md`, `the-civic-record/README.md`, `civicos/render.yaml`

- [ ] **Step 1:** Document the new settings: `CIVICOS_CORS_ALLOWED_ORIGINS`, `CIVICOS_DEMO_ADMIN_PASSWORD`, `VITE_API_BASE`. State that a hosted deployment must set the first and last or the site cannot reach the backend. Add the two backend names to `render.yaml` with `sync: false`.
- [ ] **Step 2:** Remove README claims about the complaint endpoints.
- [ ] **Step 3:** Run the full backend tests and the frontend build once more. Expected: both succeed.
- [ ] **Step 4:** Commit `docs: settings for accounts and lock-down` in each repository.
