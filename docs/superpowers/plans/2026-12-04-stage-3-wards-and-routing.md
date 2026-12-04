# Stage 3: Wards and Routing

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A new report is sent to a demonstration department automatically from its category and map location, and officers see only their own wards.

**Architecture:** PostGIS holds four illustrative ward polygons. A routing table maps ward and category to a department. Routing runs inside the filing transaction and writes its own history line. Officer access becomes department plus ward.

**Tech Stack:** Java 21, Spring Boot 3.5, PostgreSQL 16 with pgvector and PostGIS 3, Flyway, Testcontainers, React 19, Leaflet.

**Spec:** `docs/superpowers/specs/2026-12-04-citizen-reporting-design.md` (sections 4 and 6)

## Differences from the design

| Change | Reason |
|---|---|
| The suggested officer is worked out from officer wards, not stored on the routing rule | Officers are created at runtime, and there is no rule editor |
| Reports filed before this stage have no ward and stay visible to their whole department | Nobody should lose a report |

## Global Constraints

- Backend `C:\Users\Shresth\IdeaProjects\civicos`, frontend `C:\Users\Shresth\IdeaProjects\the-civic-record`, branch `feature/citizen-reporting`. Push nothing.
- New migrations start at `V34`. Never edit an applied migration.
- Tests (Docker Desktop running): `JAVA_HOME="/c/Program Files/Eclipse Adoptium/jdk-21.0.11.10-hotspot" ./gradlew test`.
- Wards are labelled, verbatim: "Illustrative wards, not official boundaries".
- Refusal text, verbatim: "This location is outside the demonstration wards."
- A person still performs `ASSIGNED`. Routing never assigns.
- All JSON uses the `ApiResponse` envelope. Routes stay deny-by-default.
- Citizens never receive an officer's name, email or id, including the suggested officer.
- Browser checks use throwaway containers and explicit environment variables, never `.env` or the Compose volume.
- Touched frontend files pass `npx eslint <file>`.

## Review Focus

1. A point on a shared edge or corner: always the lowest ward code. Task 2.
2. Latitude and longitude swapped inside the code: a point north of the dividing line but west of it must land in the north-west ward. Task 2.
3. An officer of the right department but the wrong ward: the same 404 as unknown, and cannot be assigned. Task 4.
4. Reports and officers that existed before this stage keep working. Tasks 2 and 4.
5. A retried submit returns the first report even if routing rules changed in between. Task 3.

---

### Task 1: A database image with both extensions

**Files:**
- Create: `docker/postgres/Dockerfile`
- Modify: `docker-compose.yml`, `src/test/java/com/civicos/platform/AbstractIntegrationTest.java`
- Test: `src/test/java/com/civicos/platform/DatabaseExtensionsTest.java`

**Interfaces:**
- Produces: the test database and the Compose database both offer `vector` and `postgis`.

**Values:**
- Dockerfile: `FROM pgvector/pgvector:pg16`, install `postgresql-16-postgis-3` with `--no-install-recommends`, remove apt lists.
- Tests build it with Testcontainers `ImageFromDockerfile` and `asCompatibleSubstituteFor("postgres")`, so CI needs no extra step.
- Compose uses `build: ./docker/postgres`; the volume name is unchanged.

- [ ] **Step 1: Write the failing test** `bothExtensions_areAvailable`: `SELECT name FROM pg_available_extensions WHERE name IN ('vector','postgis')` returns both.
- [ ] **Step 2:** Run `./gradlew test --tests '*DatabaseExtensionsTest'`. Expected: FAIL (only `vector`).
- [ ] **Step 3:** Add the Dockerfile and wire it in.
- [ ] **Step 4:** Run the full tests. Expected: `BUILD SUCCESSFUL`.
- [ ] **Step 5:** Commit `build: database image with pgvector and PostGIS`, including this plan.

### Task 2: Wards, rules and the router

**Files:**
- Create: `src/main/resources/db/migration/V34__wards_and_routing.sql`
- Create: `.../domain/report/application/{WardRouter,Route,WardView}.java`
- Test: `.../domain/report/WardRouterTest.java`

**Interfaces:**
- Produces:
  - `record Route(String wardCode, String wardName, Long departmentId, Long suggestedOfficerId)`; department and officer may be null
  - `Optional<Route> WardRouter.route(double latitude, double longitude, String categoryCode)`: empty when outside every ward
  - `Long WardRouter.suggestedOfficer(Long departmentId, String wardCode)`
  - `List<WardView> WardRouter.wards()` with `WardView(String code, String name, String geoJson)`

**Values:**
- `CREATE EXTENSION IF NOT EXISTS postgis`.
- `wards(code, name, boundary geometry(Polygon,4326) NOT NULL)` with a GiST index. Longitude 77.14 to 77.28 and latitude 28.55 to 28.68, split at longitude 77.21 and latitude 28.615: `DW-1` north-west, `DW-2` north-east, `DW-3` south-west, `DW-4` south-east, named "Demo Ward 1" to "Demo Ward 4".
- `routing_rules(ward_code, category_code, department_id)`, primary key on the first two. For every ward: `ROAD_DAMAGE` to `DEMO_ROADS`, `GARBAGE` to `DEMO_SANITATION`, `WATER_SUPPLY` to `DEMO_WATER`, `DRAINAGE` to `DEMO_DRAINAGE`, `STREETLIGHT` to `DEMO_LIGHTING`. No rule for `OTHER_INFRASTRUCTURE`.
- `officer_wards(officer_id, ward_code)`. The migration gives every existing officer all four wards.
- `reports` gains nullable `ward_code` and `suggested_officer_id`.
- `report_events.actor_role` becomes nullable (automatic routing has no actor).
- Containment uses `ST_Covers`, ordered by ward code, first match. Points are built longitude first.
- The suggested officer is the lowest-id officer of that department covering that ward.

- [ ] **Step 1: Write failing tests:**
  - `eachQuadrant_findsItsWard`: (28.65, 77.17) DW-1, (28.65, 77.25) DW-2, (28.58, 77.17) DW-3, (28.58, 77.25) DW-4.
  - `sharedEdgesAndCorner_takeLowestCode`: (28.615, 77.17) DW-1, (28.65, 77.21) DW-1, (28.615, 77.21) DW-1, (28.615, 77.25) DW-2.
  - `outerEdge_isInside_justBeyondIsNot`: (28.68, 77.17) present; (28.6801, 77.17) and (77.17, 28.65) empty.
  - `everyCategory_routesAsListed`, and `OTHER_INFRASTRUCTURE` has a ward but null department.
  - `suggestedOfficer_needsDepartmentAndWard`: null without a match, the matching officer otherwise.
- [ ] **Step 2:** Run `--tests '*WardRouterTest'`. Expected: FAIL.
- [ ] **Step 3:** Implement with `JdbcTemplate` native queries.
- [ ] **Step 4:** Run the full tests. Expected: `BUILD SUCCESSFUL`.
- [ ] **Step 5:** Commit `feat: demonstration wards and routing rules`.

### Task 3: Route reports when they are filed

**Files:**
- Modify: `ReportService.java`, `ReportViews.java`, `ReportSummary.java`, `ReportDetail.java`, `Report.java`, `ReportEventType.java`, `ReportController.java`, `SecurityConfig.java`, `ErrorCode.java`, `ReportTestSupport.java`
- Test: `.../domain/report/RoutedFilingTest.java`

**Interfaces:**
- Consumes: `WardRouter`.
- Produces:
  - `ReportEventType.ROUTED`
  - `ReportSummary` gains `String wardCode, String wardName` after `departmentName`
  - `ReportDetail` gains `Long suggestedOfficerId` after `assignedOfficerId` (staff only)
  - `GET /api/v1/wards` (public) returning `List<WardView>`
  - Error code `OUTSIDE_SERVICE_AREA` (400)

**Values:**
- Inside a ward with a rule: department set, history `SUBMITTED` then `ROUTED` with no actor, label `Automatic routing`, note `Sent to <department name> (<ward name>)`, visible to the citizen. Status stays `SUBMITTED`.
- Inside a ward without a rule: ward kept, no department, no `ROUTED` line.
- Outside: nothing is stored.
- `handlerLabel`: `Demo officer, <department name>, <ward name>` once assigned.
- `ReportTestSupport.validReport()` changes to `OTHER_INFRASTRUCTURE`, so earlier tests keep their unrouted starting point.

- [ ] **Step 1: Write failing tests:** `roadReport_isRoutedAndRecorded`; `otherReport_waitsForTriage`; `outsideWards_isRefusedAndNotStored` (code and verbatim message); `retry_returnsOriginalAfterRuleChange` (delete the rule between two sends with one key; restore it afterwards); `citizen_neverSeesSuggestedOfficer`; `wards_arePublic` (four, each with a `Polygon`).
- [ ] **Step 2:** Run `--tests '*RoutedFilingTest'`. Expected: FAIL.
- [ ] **Step 3:** Implement. Route inside the filing transaction, after the duplicate-key lookup.
- [ ] **Step 4:** Run the full tests. Expected: `BUILD SUCCESSFUL`.
- [ ] **Step 5:** Commit `feat: route reports by location and category`.

### Task 4: Officers scoped to wards

**Files:**
- Modify: `ReportService.java`, `StaffReportService.java`, `AdminReportController.java`, `CreateOfficerRequest.java`, `AccountService.java`, `DemoAccountSeeder.java`
- Create: `.../domain/account/domain/OfficerWards.java` (JDBC component)
- Test: `.../domain/report/WardScopeTest.java`, existing seeder, officer-account and staff tests

**Interfaces:**
- Produces:
  - `OfficerWards`: `Set<String> of(Long officerId)`, `void replace(Long officerId, Collection<String> wardCodes)`
  - `CreateOfficerRequest` gains `List<String> wardCodes`
  - `GET /api/v1/admin/officers?departmentCode&wardCode` (`wardCode` optional)

**Values:**
- An officer sees a report when the department matches and the report's ward is one of theirs, or the report has no ward. An officer with no wards sees nothing.
- This applies to viewing, the queue, transitions, assignment and reassignment.
- Creating an officer needs at least one known ward code; otherwise 400 and no account.
- The demo officer gets all four wards, also when the account already exists without any.
- Changing a report's department recomputes the suggested officer.

- [ ] **Step 1: Write failing tests:** `wrongWard_getsSame404AsUnknown`; `queue_listsOnlyOwnWards`; `admin_cannotAssignOfficerFromAnotherWard` (400); `reportWithoutWard_staysWithDepartment`; `officerWithoutWards_seesNothing`; `createOfficer_requiresKnownWard`; `demoOfficer_getsAllWards`; `changingDepartment_updatesSuggestion`.
- [ ] **Step 2:** Run them. Expected: FAIL.
- [ ] **Step 3:** Implement. The test helpers give officers all wards unless a test says otherwise.
- [ ] **Step 4:** Run the full tests. Expected: `BUILD SUCCESSFUL`.
- [ ] **Step 5:** Commit `feat: scope officers to their wards`.

### Task 5: Screens

**Files (`the-civic-record/src`):**
- Modify: `components/{LocationPicker,ReportBody,ReportList,StaffActions,OfficerAssigner}.jsx`, `pages/ReportFormPage.jsx`, `pages/reports.css`

**Interfaces:**
- Consumes: `GET /api/v1/wards`, ward fields, `suggestedOfficerId`.

**Values:**
- The map outlines and names the four wards, with "Illustrative wards, not official boundaries" beneath it. If wards cannot load, filing still works.
- A refused location shows the server's message and keeps the form.
- Report pages and lists show the ward.
- The admin's officer list is limited to the report's ward and preselects the suggested officer.

- [ ] **Step 1:** Make the changes.
- [ ] **Step 2:** Run `npm run build` and eslint. Expected: success, no output.
- [ ] **Step 3:** Browser check with throwaway services (database built from `docker/postgres`): wards drawn; a pin inside routes to a department; a pin outside is refused and the form stays; officer resolves the routed report; citizen sees the ward and routing line.
- [ ] **Step 4:** Commit `feat: show wards and automatic routing`.

### Task 6: Documentation

**Files:**
- Modify: `civicos/README.md`, `the-civic-record/README.md`

- [ ] **Step 1:** Document routing, ward scope, the new image, and under "After deploying" that the hosted database must support both `postgis` and `vector` or the backend will not start. Verify each statement against the code.
- [ ] **Step 2:** Run the full backend tests and the frontend build. Expected: both succeed.
- [ ] **Step 3:** Commit `docs: wards and routing` in each repository.
