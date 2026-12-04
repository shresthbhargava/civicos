# Stage 2: Reports, Workflow and Audit Trail

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A signed-in citizen can file a report and follow it, and staff can move it through the workflow with an unchangeable history.

**Architecture:** A new `domain/report` module in the Spring Boot app. Transition rules live in one pure class; each change and its history row are saved in one transaction with an optimistic version. The React app gains routes for citizen and staff screens.

**Tech Stack:** Java 21, Spring Boot 3.5, JPA, PostgreSQL 16, Flyway, Testcontainers, React 19, react-router-dom, Leaflet.

**Spec:** `docs/superpowers/specs/2026-12-04-citizen-reporting-design.md` (sections 4, 5, 10, 12)

## Differences from the design

| Change | Reason |
|---|---|
| Demo departments and the demo officer arrive here, not in stage 3 | A report cannot be acknowledged without a department |
| Every new report goes to the admin triage queue | Ward routing is stage 3 |
| Officers are scoped by department only | Wards are stage 3 |
| Report categories get their own table | Adding them to search categories would change search and LLM classification |
| Reopen, photos and escalation are not built | Stages 5, 4 and 5 |

## Global Constraints

- Backend `C:\Users\Shresth\IdeaProjects\civicos`, frontend `C:\Users\Shresth\IdeaProjects\the-civic-record`, branch `feature/citizen-reporting`. Push nothing.
- New migrations start at `V33`. Never edit an applied migration.
- Tests (Docker Desktop running): `JAVA_HOME="/c/Program Files/Eclipse Adoptium/jdk-21.0.11.10-hotspot" ./gradlew test`.
- Statuses are exactly `SUBMITTED`, `ACKNOWLEDGED`, `ASSIGNED`, `IN_PROGRESS`, `RESOLVED`, `REJECTED`.
- All JSON uses the `ApiResponse` envelope. Routes stay deny-by-default.
- No response shows a reporter's name or email. Citizens never receive an officer's name, email or id.
- Demo departments are named `Demo ...`. No fabricated real people or partnerships.
- Demo notice, verbatim: "This is a demonstration project. Reports do not reach any government body. Do not enter sensitive information."
- Browser checks use throwaway containers and explicit environment variables, never `.env` or the Compose volume.
- Touched frontend files pass `npx eslint <file>`.

## Review Focus

1. Two staff act on one report at once: one succeeds, one gets 409, and only one history row is added. Task 3.
2. A double click or retried submit: one report. Task 2.
3. Another citizen, or an officer of another department, uses a real tracking ID: the same 404 as an unknown ID. Tasks 2 and 3.
4. Missing, non-numeric or out-of-range coordinates, page numbers or ids: 400, never 500. Tasks 2 and 3.
5. A description with markup and emoji comes back unchanged and is shown as text; 5001 characters is refused. Tasks 2 and 5.

---

### Task 1: Schema, demo departments and history that cannot change

**Files:**
- Create: `src/main/resources/db/migration/V33__create_reports.sql`
- Create: `src/main/java/com/civicos/platform/domain/report/domain/{Report,ReportStatus,ReportEvent,ReportEventType,ReportCategory,ReportRepository,ReportEventRepository,ReportCategoryRepository}.java`
- Test: `src/test/java/com/civicos/platform/domain/report/ReportSchemaTest.java`

**Interfaces:**
- Produces:
  - `enum ReportStatus` (the six statuses); `enum ReportEventType { SUBMITTED, STATUS_CHANGED, DEPARTMENT_SET, REASSIGNED }`
  - `Report`: `id, trackingId, reporterId, categoryCode, description, latitude, longitude, addressHint, departmentId, assignedOfficerId, status, @Version long version, idempotencyKey (UUID), createdAt, updatedAt`
  - `ReportEvent`: `id, reportId, actorId, actorRole (Role), type, fromStatus, toStatus, note, citizenVisible, createdAt`
  - `ReportRepository`: `findByTrackingId(String)`, `findByReporterIdAndIdempotencyKey(Long, UUID)`
  - `ReportEventRepository`: `findByReportIdOrderByIdAsc(Long)`

**Values:**
- `departments` gains `is_demo BOOLEAN NOT NULL DEFAULT FALSE`. Insert, level `LOCAL`: `DEMO_ROADS` "Demo Municipal Roads Department", `DEMO_SANITATION` "Demo Sanitation Department", `DEMO_WATER` "Demo Water Supply Department", `DEMO_DRAINAGE` "Demo Drainage Department", `DEMO_LIGHTING` "Demo Street Lighting Department", `DEMO_WORKS` "Demo Public Works Department".
- `report_categories(code, name)`: `ROAD_DAMAGE` Road damage, `GARBAGE` Garbage, `WATER_SUPPLY` Water supply, `DRAINAGE` Drainage, `STREETLIGHT` Streetlight, `OTHER_INFRASTRUCTURE` Other public infrastructure.
- `reports`: tracking_id VARCHAR(20) unique; latitude and longitude DOUBLE PRECISION NOT NULL with range checks; address_hint VARCHAR(200); description TEXT NOT NULL; status CHECK; unique (reporter_id, idempotency_key).
- `report_events`: note VARCHAR(2000). A trigger raises on UPDATE, DELETE and TRUNCATE.

- [ ] **Step 1: Write failing tests:** `demoDepartments_areFlagged` (six rows with `is_demo`, every name starts `Demo `); `history_cannotBeUpdated`, `history_cannotBeDeleted`, `history_cannotBeTruncated` (each SQL statement throws and the row is unchanged).
- [ ] **Step 2:** Run `./gradlew test --tests '*ReportSchemaTest'`. Expected: FAIL (tables missing).
- [ ] **Step 3:** Write the migration and entities. Check Hibernate `validate` passes.
- [ ] **Step 4:** Run the full tests. Expected: `BUILD SUCCESSFUL`.
- [ ] **Step 5:** Commit `feat: report schema with append-only history`, including this plan.

### Task 2: Filing and reading reports

**Files:**
- Create: `.../domain/report/application/{ReportService,TrackingIdGenerator,CreateReportRequest,ReportSummary,ReportDetail,ReportEventView}.java`
- Create: `.../domain/report/api/ReportController.java`
- Modify: `SecurityConfig.java`, `ErrorCode.java`, `GlobalExceptionHandler.java`, `application.yaml`, test `application-test.yaml`
- Test: `.../domain/report/CitizenReportApiTest.java`

**Interfaces:**
- Consumes: Task 1; `AuthUser`.
- Produces:
  - `CreateReportRequest(String categoryCode, String description, Double latitude, Double longitude, String addressHint)`
  - `ReportSummary(String trackingId, String categoryName, String status, String departmentCode, String departmentName, Instant createdAt, Instant updatedAt)`
  - `ReportDetail(ReportSummary summary, String description, double latitude, double longitude, String addressHint, long version, String handlerLabel, String assignedOfficerName, Long assignedOfficerId, List<ReportEventView> history)`
  - `ReportEventView(String type, String fromStatus, String toStatus, String note, String actorLabel, Instant createdAt)`
  - `ReportService.view(String trackingId, AuthUser viewer)` returning `ReportDetail`
  - `GET /api/v1/report-categories` (public), `POST /api/v1/reports` (CITIZEN, header `Idempotency-Key: <UUID>`), `GET /api/v1/reports/mine?page&size` (CITIZEN), `GET /api/v1/reports/{trackingId}` (signed in)
  - Error code `REPORT_NOT_FOUND` (404)

**Values:**
- New key: 201. Repeated key by the same user: 200 with the first report, also when the two requests race.
- Tracking ID: `CIV-<year>-` plus 8 `SecureRandom` characters from `23456789ABCDEFGHJKMNPQRSTVWXYZ`; retry on collision.
- Description: required, stripped, at most 5000 characters. Page size default 10, maximum 50; newest first.
- `handlerLabel` is `Demo officer, <department name>` once assigned. For citizens `assignedOfficerName`, `assignedOfficerId` and internal events are omitted; `actorLabel` is `You`, `Demo officer` or `Admin`.
- Rate limit `civicos.rate-limit.report`, default 5 per minute per address; test config 1000.
- Add `Idempotency-Key` to the CORS allowed headers.
- A missing header, bad UUID, wrong parameter type or unknown category gives 400.

- [ ] **Step 1: Write failing tests:**
  - `citizen_filesReport`: 201, status `SUBMITTED`, no department, tracking ID matches `CIV-\d{4}-[2-9A-HJKMNP-TV-Z]{8}`, one `SUBMITTED` history row.
  - `sameKey_returnsSameReport` and `sameKey_concurrently_createsOne`.
  - `sameKey_differentUser_createsSeparate`.
  - `invalidInput_isRejected`: latitude 91, longitude "abc", missing latitude, blank and 5001-character description, unknown category, missing and malformed key, `page=-1`: all 400.
  - `markupAndEmoji_roundTrip`: `<script>x</script> 🚧` is returned unchanged.
  - `otherCitizen_getsSame404AsUnknown`.
  - `mine_listsOnlyOwn`.
  - `onlyCitizensFile`: anonymous 401, officer and admin 403.
  - `preflight_allowsIdempotencyKey`.
- [ ] **Step 2:** Run `--tests '*CitizenReportApiTest'`. Expected: FAIL.
- [ ] **Step 3:** Implement. Report and first event are saved in one transaction.
- [ ] **Step 4:** Run the full tests. Expected: `BUILD SUCCESSFUL`.
- [ ] **Step 5:** Commit `feat: citizens can file and follow reports`.

### Task 3: Workflow and staff actions

**Files:**
- Create: `.../domain/report/domain/ReportWorkflow.java`
- Create: `.../domain/report/application/{StaffReportService,TransitionRequest,SetDepartmentRequest,ReassignRequest,OfficerOption,DepartmentOption}.java`
- Create: `.../domain/report/api/{StaffReportController,AdminReportController}.java`
- Modify: `SecurityConfig.java`, `ErrorCode.java`, `UserRepository.java`
- Test: `.../domain/report/{ReportWorkflowTest,StaffReportApiTest}.java`

**Interfaces:**
- Consumes: `ReportService.view`, Task 1 repositories.
- Produces:
  - `static boolean ReportWorkflow.allows(ReportStatus from, ReportStatus to)`
  - `TransitionRequest(String toStatus, Long version, String note, Long officerId)`
  - `SetDepartmentRequest(String departmentCode, Long version)`, `ReassignRequest(Long officerId, Long version)`
  - `OfficerOption(Long id, String displayName)`, `DepartmentOption(String code, String name)`
  - `GET /api/v1/staff/reports?status&unrouted&page&size` (OFFICER, ADMIN)
  - `POST /api/v1/staff/reports/{trackingId}/transitions` (OFFICER, ADMIN) returning `ReportDetail`
  - `POST /api/v1/admin/reports/{trackingId}/reassign`, `PUT /api/v1/admin/reports/{trackingId}/department`, `GET /api/v1/admin/officers?departmentCode`, `GET /api/v1/admin/demo-departments` (ADMIN)
  - Error codes `INVALID_STATUS_TRANSITION` (400), `STALE_VERSION` (409)

**Rules:**

| From | To | Who | Needs |
|---|---|---|---|
| SUBMITTED | ACKNOWLEDGED | department officer, admin | department already set |
| ACKNOWLEDGED | ASSIGNED | officer (self only), admin | officer of that department |
| ASSIGNED | IN_PROGRESS | assigned officer, admin | |
| IN_PROGRESS | RESOLVED | assigned officer, admin | note |
| first four statuses | REJECTED | department officer, admin | note |

- On `ASSIGNED`, an officer may omit `officerId` (meaning themselves); an admin must give it.
- Department can be set by admin only, only while `SUBMITTED`, only to a demo department. Reassign: admin, `ASSIGNED` or `IN_PROGRESS`.
- Officers see only their department's reports; others, and unrouted ones, give 404. An officer without a department sees none.
- Right department but not permitted (for example not the assigned officer): 403.
- `version` is required; a stale one gives 409 with nothing written.
- Notes on `RESOLVED` and `REJECTED` are visible to the citizen; all other notes are internal. Notes at most 2000 characters.

- [ ] **Step 1: Write failing tests:**
  - `ReportWorkflowTest.everyPair`: all 36 pairs, true for exactly the pairs in the table.
  - `fullPath_recordsEveryStep`: submit, set department, acknowledge, assign, start, resolve gives six history rows in order with actor and time.
  - `rejectAndResolve_requireNote`.
  - `officerScope`: other department and unrouted give 404 for view, queue and transition.
  - `officer_cannotAssignOthers_orProgressUnassigned`: 403.
  - `staleVersion_conflicts` and `concurrentTransitions_oneWins` (statuses {200, 409}, one new row).
  - `failedTransition_writesNothing`.
  - `citizen_seesOutcomeNotInternalNotes`: resolution note present; internal note, officer name and id absent.
  - `staffRoutes_refuseCitizens`: 403; `departmentRoute_refusesOfficer`: 403.
  - `badInput_is400`: unknown status, missing version, officer id of a citizen, real (non-demo) department.
- [ ] **Step 2:** Run these tests. Expected: FAIL.
- [ ] **Step 3:** Implement. Compare the version, then rely on `@Version` for the race; map `ObjectOptimisticLockingFailureException` to `STALE_VERSION`.
- [ ] **Step 4:** Run the full tests. Expected: `BUILD SUCCESSFUL`.
- [ ] **Step 5:** Commit `feat: staff workflow with audit trail`.

### Task 4: Demo officer and reserved demo addresses

**Files:**
- Modify: `DemoAccountSeeder.java`, `AccountService.java`, `application.yaml`, `render.yaml`
- Test: `DemoAccountSeederTest.java`, `AuthApiTest.java`

**Interfaces:**
- Produces: `officer@demo.civicos.test`, "Demo Officer", department `DEMO_ROADS`, created when `civicos.demo.officer-password` (env `CIVICOS_DEMO_OFFICER_PASSWORD`) is set.

- [ ] **Step 1: Write failing tests:** `seeder_createsOfficerInRoads`; `seeder_withoutOfficerPassword_createsNoOfficer`; `register_demoDomain_isRefused` (any case of `@demo.civicos.test` gives 400); `seeder_existingCitizen_isNotPromoted`.
- [ ] **Step 2:** Run them. Expected: the first three FAIL.
- [ ] **Step 3:** Implement. The refusal applies to public registration and officer creation, not to the seeder.
- [ ] **Step 4:** Run the full tests. Expected: `BUILD SUCCESSFUL`.
- [ ] **Step 5:** Commit `feat: seed a demo officer and reserve demo addresses`.

### Task 5: Citizen screens

**Files (`the-civic-record/src`):**
- Create: `pages/{ReportFormPage,MyReportsPage,ReportDetailPage}.jsx`, `components/{LocationPicker,StatusTimeline,SiteNav,RequireSignIn}.jsx`, `pages/reports.css`
- Modify: `main.jsx`, `App.jsx`, `components/AccountabilitySearch.jsx`, `api.js`, `package.json`

**Interfaces:**
- Consumes: `apiFetch`, `useAuth`, Task 2 endpoints.
- Produces: `HashRouter` routes `/`, `/report`, `/my-reports`, `/reports/:trackingId`; `apiFetch(path, { headers })` for extra headers; `<StatusTimeline history={ReportEventView[]} />`; `<RequireSignIn roles={[...]}>`.

**Values:**
- `HashRouter`, so static hosting needs no rewrite rules. `npm install react-router-dom leaflet`.
- Map centre `28.6139, 77.2090`, zoom 13, OpenStreetMap tiles with attribution. Clicking sets the pin; "Use my location" is optional; latitude and longitude can also be typed.
- The form holds one `crypto.randomUUID()` key until a report is created, and disables submit while sending.
- The form shows the demo notice. Accountability search and the top strip link to "Report a local problem".
- Keep the newspaper style; usable at 375 px width.

- [ ] **Step 1:** Install packages, add routing; the home page looks as before.
- [ ] **Step 2:** Build the form with `LocationPicker`.
- [ ] **Step 3:** Build My reports and the detail page with the timeline; unknown ID shows "Report not found".
- [ ] **Step 4:** Run `npm run build` and `npx eslint` on touched files. Expected: success, no output.
- [ ] **Step 5:** Browser check with throwaway services: register, file a report with a pin, see it listed, open it, double-click submit gives one report, markup in a description shows as text, 375 px layout, no console errors.
- [ ] **Step 6:** Commit `feat: file and follow reports`.

### Task 6: Staff screens

**Files:**
- Create: `pages/{StaffQueuePage,StaffReportPage}.jsx`, `components/StaffActions.jsx`
- Modify: `main.jsx`, `components/SiteNav.jsx`

**Interfaces:**
- Consumes: Task 3 endpoints, `StatusTimeline`, `RequireSignIn`.
- Produces: routes `/staff`, `/staff/reports/:trackingId`, linked only for OFFICER and ADMIN.

**Values:**
- Queue filters by status; admin also has "Needs triage" (`unrouted=true`).
- Only actions allowed for the current status and role are shown. Resolve and reject require a note.
- On 409 show "This report changed since you opened it. It has been reloaded." and reload.

- [ ] **Step 1:** Build the queue and detail page with actions.
- [ ] **Step 2:** Run `npm run build` and eslint. Expected: success, no output.
- [ ] **Step 3:** Browser check: admin triages and sets a department; officer acknowledges, assigns to self, starts, resolves with a note; citizen sees the note; a stale second tab shows the reload message.
- [ ] **Step 4:** Commit `feat: staff queue and report actions`.

### Task 7: Documentation

**Files:**
- Modify: `civicos/README.md`, `the-civic-record/README.md`

- [ ] **Step 1:** Document the workflow, new endpoints, `CIVICOS_DEMO_OFFICER_PASSWORD`, how to try the full path, and what is not built yet (routing, photos, reopening, escalation). Verify each statement against the code.
- [ ] **Step 2:** Run the full backend tests and the frontend build. Expected: both succeed.
- [ ] **Step 3:** Commit `docs: reporting workflow` in each repository.
