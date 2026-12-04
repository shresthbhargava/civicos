# CivicOS
AI-Powered Civic Intelligence Platform

Know who's accountable for a civic issue.

![Java 21](https://img.shields.io/badge/Java-21-orange)
![Spring Boot 3.5](https://img.shields.io/badge/Spring_Boot-3.5-green)
![React](https://img.shields.io/badge/React-19-blue)

This is a demonstration project. It is not a government service, and nothing entered here reaches any government body.

---

## Overview

A plain-language search resolves to the responsible government department, its accountability chain, linked legislation, suggested citizen actions and, where one is recorded, a link to the department's own portal.

**The Civic Record** is the newspaper-style frontend. It shows civic news, matches some headlines to a department, and drafts RTI applications.

**Citizen reporting (demonstration).** Signed-in citizens can file a report of a local problem and follow it; demonstration staff move it through a workflow with an append-only history. Reports do not reach any government body. See [Citizen Reports](#citizen-reports). The design is in [`docs/superpowers/specs`](docs/superpowers/specs/2026-12-04-citizen-reporting-design.md).

**Officials are not shown.** The seeded officials have not been checked against an official source, so they are marked unverified and left out of every response. No endpoint marks an official as verified yet.

## What a Search Returns

**Input:** `exam leak` (one of the matches)

| Field | Result |
|-------|--------|
| Responsible Department | National Testing Agency |
| Current Official | None shown (no verified officials) |
| Accountability Chain | National Testing Agency → Ministry of Education |
| Linked Law | Right to Information Act, among others |
| Portal Link | The department's recorded portal URL |
| Citizen Actions | File complaint with the examining body, use the NTA grievance portal, file RTI, and so on |

## Architecture

```text
┌──────────────────────────────────────────────────────────────────┐
│                  The Civic Record (Frontend)                     │
│                     React 19 • Vite • Vercel                     │
│   Accountability search • News • RTI drafts • Sign in            │
└────────────────────────────────┬─────────────────────────────────┘
                                 │  REST, bearer token where needed
                                 ▼
┌──────────────────────────────────────────────────────────────────┐
│              CivicOS Backend API (Spring Boot 3.5)               │
│                         Java 21 • Render                         │
│                                                                  │
│  Security             Deny by default, accounts, rate limits     │
│  Incident Search      Keyword → pgvector → Groq classification   │
│  Accountability       Recursive CTE, department hierarchy, acts  │
│  News & Daily Edition NewsData.io, headline matching             │
│  RTI Drafts           Groq questions, template fallback          │
│  Kafka                Search events, logged by a consumer        │
└──────────────┬────────────────────────────────┬──────────────────┘
               ▼                                ▼
┌───────────────────────────────┐   ┌──────────────────────────────┐
│ PostgreSQL 16 + pgvector/GIS  │   │ Redis                        │
│ (Supabase when hosted)        │   │ Cache                        │
└───────────────────────────────┘   └──────────────────────────────┘
```

## Tech Stack

| Layer | Technology | Purpose |
|-------|-----------|---------|
| **Frontend** | React 19, Vite | Newspaper-style SPA |
| **Backend** | Java 21, Spring Boot 3.5 | REST API |
| **Security** | Spring Security | Opaque bearer tokens, roles |
| **Database** | PostgreSQL 16 (Supabase) | Primary data store |
| **Cache** | Redis | Search results, officials, accountability chains |
| **Migrations** | Flyway | Schema versioning |
| **ORM** | Spring Data JPA, Hibernate | Data access |
| **Search** | GIN indexes, pgvector | Keyword search; semantic search is currently broken (see Three-Tier Search) |
| **LLM** | Groq (Llama 3.3 70B) | Classification fallback, RTI questions |
| **Embeddings** | Ollama (nomic-embed-text) | Vector search |
| **News** | NewsData.io API | Civic news |
| **Events** | Apache Kafka | Search events |
| **CI/CD** | GitHub Actions, GitLab | Tests and deploy; compile check and security scans |
| **Testing** | JUnit 5, Testcontainers | Integration tests |

---

## Features

### Accounts and Access
- Anyone can register as a citizen. An admin creates officer accounts, each tied to a department.
- Sign-in returns a bearer token that lasts 12 hours; signing out revokes it.
- Routes are closed unless listed as public. Admin routes and `/actuator/**` (other than health and info) need the admin role.
- Login, registration, report filing and RTI drafting are rate limited per client address.

### RTI Draft Generator
Builds an RTI application draft citing Section 6(1) of the RTI Act, 2005, with four questions from Groq (template questions if no Groq key is set or the call fails). The draft is addressed to the Public Information Officer of the chosen department; no officer is named unless a verified one exists.

### Three-Tier Search

| Tier | Method | Needs |
|------|--------|-------|
| 1 | GIN-indexed keyword match | Database |
| 2 | pgvector embedding similarity (**broken, known bug**) | Ollama, and embeddings generated by an admin |
| 3 | Groq Llama 3.3 70B classification | `GROQ_API_KEY` |

Each tier runs only if the one before it found nothing.

**Known bug: tier 2 is currently broken.** When Ollama is reachable, a search without a keyword match returns `500`. Leave Ollama off (not running at `OLLAMA_URL`).

### Daily News Edition
- Fetches Indian politics news from NewsData.io every 6 hours
- Builds a front page at 06:00 server time from the latest stored articles
- Adds a department only to headlines that contain one of a fixed set of civic keywords and match a category
- An admin can trigger a fetch or regenerate the edition

---

## Citizen Reports

A report has a category, a description (up to 5000 characters), coordinates and an optional landmark. It gets a random tracking ID such as `CIV-2026-7K3F9Q2M`. The ID is a reference, not a password: only the reporter, officers of the report's department and ward, and admins can open it. Anyone else gets "not found".

| From | To | Who | Needs |
|------|----|-----|-------|
| (new) | `SUBMITTED` | Citizen | category, description, location |
| `SUBMITTED` | `ACKNOWLEDGED` | Officer of the department and ward, Admin | a department already set |
| `ACKNOWLEDGED` | `ASSIGNED` | Officer (to themselves), Admin | an officer of that department who covers the ward |
| `ASSIGNED` | `IN_PROGRESS` | Assigned officer, Admin | |
| `IN_PROGRESS` | `RESOLVED` | Assigned officer, Admin | explanation |
| any of the first four | `REJECTED` | Officer of the department, Admin | reason |

- **Routing.** Four illustrative wards (`DW-1` to `DW-4`, not official boundaries) cover longitude 77.14 to 77.28 and latitude 28.55 to 28.68 over central Delhi. PostGIS finds the ward containing the pin; a point on a shared edge takes the lowest ward code. Outside every ward the report is refused and not stored.
- Road damage, garbage, water supply, drainage and streetlight reports go to the matching demonstration department automatically, and the history records it. "Other public infrastructure" waits in the admin's triage queue.
- Routing only **suggests** an officer (the longest-standing one of that department covering the ward). A person still assigns.
- **Officers** see reports of their own department in their own wards. Reports filed before wards existed have no ward and stay visible to the department. An officer with no wards sees nothing. Creating an officer (`POST /api/v1/admin/officers`) requires `departmentCode` and `wardCodes`.
- There is no screen or endpoint for editing wards or routing rules; they are set by database migration.
- Each change is saved together with its history row. A database trigger refuses updates, deletes and truncation of that history.
- Each change carries the report's version, so a stale request gets `409` and writes nothing.
- Citizens see every step, the explanation or reason when closed, but no internal notes and no officer's name. No response includes the reporter's name or email.
- Departments are made up (`Demo ...`).

**Try the whole path:** set `CIVICOS_DEMO_ADMIN_PASSWORD` and `CIVICOS_DEMO_OFFICER_PASSWORD`, start both apps, then (1) register as a citizen and file a road damage report with a pin inside a ward, (2) sign in as `officer@demo.civicos.test` and acknowledge it, assign it to yourself, start and resolve it, (3) sign in as `admin@demo.civicos.test` to see all reports and triage "Other" ones, (4) sign in as the citizen again to read the outcome.

**Not built yet:** photos, reopening, escalation of overdue reports, and a screen for creating officer accounts.

| Method | Endpoint | Access |
|--------|----------|--------|
| `GET` | `/api/v1/report-categories` | Public |
| `GET` | `/api/v1/wards` | Public |
| `POST` | `/api/v1/reports` (header `Idempotency-Key: <UUID>`) | Citizen |
| `GET` | `/api/v1/reports/mine` | Citizen |
| `GET` | `/api/v1/reports/{trackingId}` | Reporter, officer of its department and ward, Admin |
| `GET` | `/api/v1/staff/reports` | Officer, Admin |
| `POST` | `/api/v1/staff/reports/{trackingId}/transitions` | Officer, Admin |
| `PUT` | `/api/v1/admin/reports/{trackingId}/department` | Admin |
| `POST` | `/api/v1/admin/reports/{trackingId}/reassign` | Admin |
| `GET` | `/api/v1/admin/officers?departmentCode=` | Admin |
| `GET` | `/api/v1/admin/demo-departments` | Admin |

## API Endpoints

Responses are wrapped as `{success, data, error}`. Send tokens as `Authorization: Bearer <token>`.

| Method | Endpoint | Access | Description |
|--------|----------|--------|-------------|
| `POST` | `/api/v1/auth/register` | Public | Create a citizen account |
| `POST` | `/api/v1/auth/login` | Public | Sign in, returns a token |
| `GET` | `/api/v1/auth/me` | Signed in | Current account |
| `POST` | `/api/v1/auth/logout` | Signed in | Revoke the token |
| `GET` | `/api/v1/incidents/search?query=` | Public | Three-tier incident search |
| `GET` | `/api/v1/incidents/categories` | Public | Incident categories |
| `GET` | `/api/v1/departments/{code}` | Public | Department details |
| `GET` | `/api/v1/departments/{code}/officials?asOf={date}` | Public | Verified officials on a date (default today) |
| `GET` | `/api/v1/departments/{code}/officials/history` | Public | Verified posting history |
| `GET` | `/api/v1/news/latest` | Public | Latest civic news |
| `GET` | `/api/v1/news/edition/today` | Public | Most recent front page |
| `GET` | `/api/v1/projects`, `/api/v1/fiscal-health` | Public | Hand-entered, unverified figures |
| `POST` | `/api/v1/rti/generate` | Public | RTI draft |
| `POST` | `/api/v1/news/fetch` | Admin | Fetch news now |
| `POST` | `/api/v1/news/edition/generate?force=true` | Admin | Regenerate today's edition |
| `POST` | `/api/v1/admin/officers` | Admin | Create an officer account |
| `POST` | `/api/v1/admin/generate-embeddings` | Admin | Generate category embeddings |
| `DELETE` | `/api/v1/admin/cache` | Admin | Clear caches |

```bash
curl "http://localhost:8080/api/v1/incidents/search?query=exam+leak&stateCode=DL"
```

## Project Structure

```text
src/main/java/com/civicos/platform/
├── common/
│   ├── ai/                    # EmbeddingService, LlmClassificationService
│   ├── cache/                 # Admin cache clearing
│   ├── exception/             # Global exception handling, ErrorCode enum
│   ├── kafka/                 # SearchEventProducer, SearchEventConsumer
│   ├── logging/               # Request tracing filter
│   ├── response/              # ApiResponse envelope
│   └── security/              # Token authentication, rate limiting
├── config/                    # Security and CORS, Kafka, Redis, OpenAPI
└── domain/
    ├── account/               # Accounts, tokens, demo admin
    ├── act/                   # Acts & Legislation
    ├── department/            # Department Hierarchy
    ├── fiscal/                # State fiscal figures
    ├── health/                # Status endpoint
    ├── incident/              # Incident Search
    ├── news/                  # News & Edition
    ├── official/              # Officials & Postings
    ├── project/               # Government projects
    └── rti/                   # RTI drafts
```

## Database Highlights

Temporal postings: a PostgreSQL exclusion constraint prevents two officials from holding postings in the same department over overlapping dates.

```sql
EXCLUDE USING gist (
  department_id WITH =,
  daterange(start_date, COALESCE(end_date,'9999-12-31'),'[]') WITH &&
)
```

### Recursive Accountability

```sql
WITH RECURSIVE accountability_chain AS (
  SELECT id, name, code, parent_department_id, 0 AS depth
  FROM departments WHERE id = :departmentId
  UNION ALL
  SELECT d.id, d.name, d.code, d.parent_department_id, ac.depth + 1
  FROM departments d
  INNER JOIN accountability_chain ac ON d.id = ac.parent_department_id
)
SELECT * FROM accountability_chain ORDER BY depth ASC
```

## Getting Started

### Prerequisites

- Java 21 (Eclipse Adoptium; the build's toolchain asks for it)
- Docker Desktop
- Git
- Optional: Groq and NewsData.io API keys

### Run

```bash
# Clone
git clone https://gitlab.com/shresthbhargava/civic-record.git
cd civic-record

# Start PostgreSQL, Redis and Kafka (the app's defaults point at these).
# The first run builds the database image in docker/postgres (pgvector + PostGIS).
docker-compose up -d

# Run on http://localhost:8080
./gradlew bootRun
```

The frontend (a separate repository, `the-civic-record`) runs on `http://localhost:5173`, which the backend allows by default.

### Settings

All are environment variables.

| Variable | Default | Purpose |
|----------|---------|---------|
| `CIVICOS_CORS_ALLOWED_ORIGINS` | `http://localhost:5173` | Comma-separated site addresses allowed to call the API from a browser. Exact matches: scheme and host, no trailing slash. |
| `CIVICOS_DEMO_ADMIN_PASSWORD` | empty (no demo admin) | Creates the admin `admin@demo.civicos.test` at startup. See below. |
| `CIVICOS_DEMO_OFFICER_PASSWORD` | empty (no demo officer) | Creates the officer `officer@demo.civicos.test` in the demo roads department at startup. |
| `DB_URL`, `DB_USERNAME`, `DB_PASSWORD` | local docker-compose database | PostgreSQL connection |
| `REDIS_HOST`, `REDIS_PORT`, `REDIS_PASSWORD`, `REDIS_SSL` | `localhost`, `6379`, empty, `false` | Redis connection; search and RTI drafting use the cache |
| `GROQ_API_KEY` | empty | Search tier 3 and RTI questions |
| `NEWSDATA_API_KEY` | empty | News fetching |
| `SPRING_KAFKA_BOOTSTRAP_SERVERS` | `localhost:9092` | Kafka brokers (see the note below) |
| `OLLAMA_URL` | `http://localhost:11434` | Embeddings for search tier 2, which is currently broken (known bug): with Ollama reachable, a search without a keyword match returns `500`, so leave Ollama off |

**A hosted deployment must set `CIVICOS_CORS_ALLOWED_ORIGINS` here and `VITE_API_BASE` in the frontend build, or the site cannot reach the backend.**

**Demo admin.** The password must be at least 10 characters and at most 72 bytes; otherwise the application fails to start while the account does not yet exist. An existing account is never changed: changing the variable later does not change the password, and if someone has already registered that email, they are not promoted and no admin is created.

**Kafka.** Set `SPRING_KAFKA_BOOTSTRAP_SERVERS`. The `kafka:` block in `application.yaml` sits outside `spring:`, so it is not read, and neither is the `KAFKA_BOOTSTRAP_SERVERS` variable it mentions.

### Tests

```bash
./gradlew test
```
Tests use Testcontainers, so Docker must be running.

## CI/CD

| Pipeline | When | What it does |
|----------|------|-------------|
| GitHub Actions | Pushes and pull requests to `main` | Tests and build; a push to `main` then triggers the Render deploy hook |
| GitLab CI | Pushes | Compile check, SAST, secret detection (it does not run the tests) |

## Deployment

| Component | Platform |
|-----------|----------|
| Frontend | Vercel |
| Backend | Render |
| Database | Supabase |

### Before merging to `main`

A push to `main` deploys, so check the hosted database **first**. It must offer both the `postgis` and `vector` extensions and let the app's user create them: the backend runs `CREATE EXTENSION postgis` at startup and will not start otherwise. In the database's SQL editor:

```sql
SELECT name FROM pg_available_extensions WHERE name IN ('postgis', 'vector');
CREATE EXTENSION IF NOT EXISTS postgis;
```

Both names should be listed and the second statement should succeed. On a host that installs extensions into a separate schema (Supabase often uses `extensions`), also confirm that schema is on the app user's `search_path`. None of this has been tried against a hosted database. Deploy the backend before the frontend.

Locally, after the image's Dockerfile changes, rebuild with `docker compose up -d --build`.

### After deploying

1. Set `CIVICOS_CORS_ALLOWED_ORIGINS` on the backend to the site's address, and `VITE_API_BASE` on the frontend to the backend's address. `VITE_API_BASE` is read at build time, so rebuild the frontend after changing it.
2. Set `CIVICOS_DEMO_ADMIN_PASSWORD` (at least 10 characters) and, for a demo officer, `CIVICOS_DEMO_OFFICER_PASSWORD`. Public registration refuses `@demo.civicos.test` addresses.
3. Force-regenerate today's news edition as admin, so the front page is not one built before this release. With no stored articles nothing is regenerated, even though the call reports success, so fetch first:

   ```bash
   API=https://your-backend.example
   # Sign in and copy data.token from the response
   curl -X POST "$API/api/v1/auth/login" -H "Content-Type: application/json" \
     -d "{\"email\":\"admin@demo.civicos.test\",\"password\":\"$CIVICOS_DEMO_ADMIN_PASSWORD\"}"
   TOKEN=paste-token-here
   curl -X POST "$API/api/v1/news/fetch" -H "Authorization: Bearer $TOKEN"
   curl -X POST "$API/api/v1/news/edition/generate?force=true" -H "Authorization: Bearer $TOKEN"
   ```

4. Check that the rate limiter sees real client addresses behind the host's proxy. From one network, send more than 10 wrong-password logins within a minute until you get `429`, then immediately try one from a different network (for example a phone on mobile data). It should get `401`. A `429` there means all visitors share one limit: the proxy's address is not one the server trusts for `X-Forwarded-For` (see `server.tomcat.remoteip.internal-proxies`). Also repeat the first test with a different made-up `X-Forwarded-For` header on each request; it should still reach `429`.

Rate limit counts are held in memory, so each application instance limits on its own.

## Roadmap
- [x] User accounts
- [x] Citizen reporting: filing, workflow and audit trail
- [x] Map-based routing to demonstration wards
- [ ] Photos, reopening and escalation
- [ ] Verified official records
- [ ] Saved RTI drafts
- [ ] Cloud embeddings for semantic search in production
- [ ] WhatsApp bot integration for RTI filing
- [ ] State-level department data expansion

## License

MIT License.

---

<div align="center">

**Built with determination for 1.4 billion citizens.**

**Built by Shresth Bhargava**

</div>
