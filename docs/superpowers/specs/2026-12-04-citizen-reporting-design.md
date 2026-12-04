# CivicOS citizen reporting: design

Date: 2026-12-04. Status: approved 2026-12-04.

Code: backend `civicos/`, frontend `the-civic-record/` (sibling folder).

## 1. Intent

Citizens who report a local problem (road, garbage, water, drainage, streetlight) often cannot tell where the report went, who is handling it, or whether anything happened. CivicOS should show all of that.

It is a portfolio and engineering demonstration. It is not an operating government complaint service.

## 2. Goals, non-goals, anti-goals

**Goals**
- Report with category, description, map location and optional photos.
- Route by issue type and geography to a department and a demonstration officer.
- Tracking ID, six statuses, full timestamped audit trail.
- Role-based access; private personal data and photos.
- Proof on resolution, reopening, and escalation of overdue reports.
- Keep RTI, accountability search, fiscal data, projects and news.
- Meaningful tests and a clean citizen experience.

**Non-goals**
- Government integrations, real officer identities, real complaint delivery.
- Email or SMS, password reset, account deletion, mobile apps.
- A screen for editing wards or routing rules.
- More than one city.
- Live data for officials, fiscal figures or projects.
- Fixing semantic search (see Follow-ups).

**Anti-goals (any of these is a failure)**
- Anything that looks like a real officer or government partnership.
- Personal data or photos visible to someone without permission.
- A status change with no audit record.
- Breaking the existing civic information features.

## 3. Approaches

| Approach | Trade-off |
|---|---|
| **A. Modules in the existing Spring Boot app, PostGIS routing** (chosen) | Real geographic routing; database must support PostGIS and pgvector |
| B. Same app, location picked from dropdowns | Simpler; wrong wards likely, little engineering depth |
| C. Separate reporting service over Kafka | Shows distributed design; cost and failure handling not justified at this size |

The user chose A.

## 4. Roles and access

| Role | Can do |
|---|---|
| Anonymous | Read civic information, generate RTI drafts |
| Citizen | Register, file reports, see and follow up on own reports only, reopen |
| Officer | See and update reports for their own department and wards |
| Admin | All reports, assign, create officer accounts, run admin actions |

- Accounts use email and password (BCrypt). Sign-in returns a random bearer token; only its hash is stored, it expires, and sign-out revokes it.
- Registration always creates a Citizen.
- Demo officer and admin accounts are seeded only when their passwords are supplied by environment variables.
- Asking for someone else's report returns "not found".
- CORS allows configured frontend origins only.
- Sign-in, registration and report submission are rate limited.
- Registration and report screens say this is a demonstration and ask people not to enter sensitive information.

**Existing endpoints**
- Public: civic information reads and RTI generation (rate limited).
- Admin only: news fetch, edition generation, cache clear, embedding generation, metrics.
- Public actuator: health and info only.
- Removed: `/api/v1/complaints/**` and `/api/v1/status/error-test`.
- The frontend's public "refresh edition" button is removed.

## 5. Reports and workflow

| From | To | Who | Required |
|---|---|---|---|
| (new) | SUBMITTED | Citizen | category, description, location |
| SUBMITTED | ACKNOWLEDGED | Officer, Admin | |
| ACKNOWLEDGED | ASSIGNED | Officer (to self), Admin | an officer |
| ASSIGNED | IN_PROGRESS | Assigned officer, Admin | |
| IN_PROGRESS | RESOLVED | Assigned officer, Admin | explanation; photo optional |
| SUBMITTED, ACKNOWLEDGED, ASSIGNED or IN_PROGRESS | REJECTED | Officer, Admin | reason |
| RESOLVED | ACKNOWLEDGED (reopen) | Owner, within 14 days | reason |

- No other transitions are allowed. REJECTED is final.
- Reassignment is allowed in ASSIGNED and IN_PROGRESS and is recorded without a status change.
- Reopening clears the assignment and restarts deadlines.
- Each change carries the report's version number. A stale version gets a conflict response, so two people cannot overwrite each other.
- The status change and its history record are saved in one transaction.
- History records actor, role, time, event type, old and new status, a note, and whether the note is visible to the citizen.
- A database trigger rejects updates and deletes on history.
- Tracking IDs are random and unique (for example `CIV-2026-7K3F9Q2M`). They are references, not passwords.
- A repeated submit of the same form (same idempotency key) creates one report.
- Citizens see officers by demo role label, for example "Demo officer, Roads, Ward 3".

## 6. Routing

- Demo wards are polygons in PostGIS. A routing rule maps ward and category to a department and a default officer.
- Reportable categories: road damage, garbage, water supply, drainage, streetlight, other public infrastructure. They are marked separately from the existing search categories, whose default departments are often national bodies.
- Departments are new demonstration records, flagged as such and named "Demo ...". They never reuse real ministry records.
- Routing sets the department and suggested officer at submission. A person still performs ASSIGNED.
- A point outside every ward is refused with a clear message. Nothing is guessed.
- No matching rule, or "other": the report goes to an admin triage queue. An admin sets the department (recorded in history) before it can be acknowledged.
- An officer can only be assigned to reports of their own department.
- A point on a shared boundary goes to the lowest ward code.
- The report keeps the ward and department chosen, so later rule changes do not rewrite history.

**Builder's call, please check:** the demo city is four illustrative wards drawn over central Delhi, labelled "not official boundaries". Ward shapes are data and can be replaced.

## 7. Evidence

- JPEG or PNG, up to 5 MB each, 3 per submission and 3 per resolution, with a pixel-size limit.
- Type is checked from file content. Images are re-encoded, which strips embedded location and device data.
- Files get random names, live outside any public folder, and are served only through an endpoint that checks permission.
- Storage sits behind an interface. This work delivers local disk storage. Cloud object storage is needed before any hosted deployment, because free hosting does not keep local files.

## 8. Escalation

- Each reportable category has an acknowledge deadline and a resolve deadline, configurable so a demo can use short ones.
- A scheduled job flags overdue reports and records one escalation event per missed deadline. After downtime it catches up without duplicates.
- Admins see an overdue queue.
- The owner of an overdue report can add a follow-up, at most one per day.

## 9. Existing civic information

- Behaviour is kept.
- The three seeded officials are marked unverified. Their names are not shown, and RTI drafts address the "Public Information Officer".
- Fiscal and project pages say the figures are hand-entered and unverified.
- News editions stop guessing a department from a headline's first word. No keyword match means no department shown.
- The old `complaints` table and its rows are left in place and no longer used.

## 10. Frontend

- Screens: register and sign in; report form with a map pin (Leaflet, OpenStreetMap); my reports; report detail with timeline and photos; officer queue; admin triage, overdue and officer accounts.
- The existing newspaper style is kept. Screens work on a phone.
- "File complaint" in accountability search opens the new report form. The old complaint form and tracker are removed.
- The backend address comes from one environment setting.

## 11. Constraints

- Java 21, Spring Boot 3.5, PostgreSQL 16, Flyway (new migrations start at V31), React 19, Vite.
- Local builds need `JAVA_HOME` set to JDK 21.
- Tests and local running need Docker Desktop.
- A local database image with both pgvector and PostGIS replaces the current one in Compose, tests and CI.
- A push to `main` triggers deployment, so work happens on a branch. Deployment is outside this design.

## 12. Testing

Integration tests against a real database cover:
- every allowed and forbidden transition;
- each role against each protected endpoint, including another citizen's report;
- routing inside, outside and on the edge of wards;
- history being written with each change and being unchangeable;
- concurrent updates and repeated submits;
- rejected file types and sizes, metadata stripping, photo access;
- escalation running twice without duplicates;
- existing civic endpoints still responding.

The frontend must build and lint cleanly in the files this work touches.

## 13. Build order

Each stage ends working and tested, with the screens needed to try it.

1. Accounts, roles, endpoint lock-down, honesty fixes from section 9.
2. Reports, workflow, audit trail.
3. Wards, routing, demo departments and officers.
4. Evidence.
5. Escalation and reopening.
6. Finished citizen, officer and admin screens.

## 14. Left to the builder

Package layout, table and endpoint names, token lifetime, rate limits, deadline defaults, and screen layout details.

## Follow-ups outside this work

- Semantic search queries a missing column and misreads its result columns.
- A built `.jar` and stray empty files are committed or left in the backend folder.
- Cloud storage adapter and hosting; the live backend was not responding on 2026-12-04.
