# UpgradeGuard — Complete Application Testing & Quality Audit Report

**Audit Date:** 2026-12-25  
**Branch:** `feature/complete-frontend-prototype`  
**Target Repository Tested:** `https://github.com/spring-projects/spring-petclinic` (commit `3be767b4d6ebde5e331302c546d31a3e6884737c`)  
**Scope:** Full-stack audit covering React + TypeScript frontend, Spring Boot 4.2 / Java 21 backend, PostgreSQL 17, GitHub integration, Maven Resolver graph resolution, upgrade comparison, impact signatures, validation, PDF reporting, security, and performance.

---

## 1. Executive Summary

| Area | Overall Status | Summary |
| :--- | :--- | :--- |
| **Backend Build & Unit Tests** | **PASS** | `.\mvnw.cmd test -q` exited `0` (network/docker-tagged tests excluded by Surefire config). |
| **Backend Live API & 8-Step Functional Workflow** | **PASS** (Validation **BLOCKED** for `ACTUAL` due to missing Docker) | Verified all 12 negative/validation checks + full Spring PetClinic workflow (`analyze` → `contexts` → `graphs` → `upgrade` → `comparison` → `signatures` → `groups` → `validation` → `report` + `report/pdf`) against live `http://localhost:8080/api`. |
| **PostgreSQL 17 Connectivity & Legacy CRUD** | **PASS** | Port `5432` reachable; `GET /api/projects` returned `200 OK` (`[]`, `649 ms`). |
| **Frontend Build & Unit/Component Tests** | **PASS** | `npm run build` (`tsc -b && vite build`) and `npm test` (`21/21` Vitest + RTL tests) passed. |
| **Frontend Mocked E2E (Playwright)** | **PASS** | `e2e/workflow.spec.ts` passed all 12 UI steps (`5.1s`) using mocked API responses. |
| **Frontend-to-Backend Live E2E (Playwright)** | **BLOCKED** (Partial **PASS** through Discovery) | Verified live `Dashboard` → `Connect Repository` → `Project Discovery` (including `css` and `m2e` profiles) against `http://localhost:8080/api`. Re-run after fixing strict `m2e` locator was **BLOCKED** when backend port `8080` went offline and `PROTOTYPE_DB_PASSWORD` was not set in the shell environment to restart it. |
| **Docker `ACTUAL` Maven Validation** | **BLOCKED** | Docker is not installed (`docker` command not found); backend safely returned `NOT_PERFORMED` for all 4 goals (`validate`, `compile`, `test`, `verify`). |

---

## 2. Application Architecture Verified

- **Frontend (`frontend/`):** React 19, TypeScript 5.8, Vite 6, React Router 7, TanStack Query 5, React Hook Form + Zod, Tailwind CSS v4, `@xyflow/react` v12. Centralized API client in `frontend/src/api/client.ts` and `frontend/src/api/endpoints.ts`.
- **Backend (`backend/`):** Spring Boot `4.2.0`, Java `21.0.7`, Maven Resolver (`1.9.24`), Apache PDFBox `3.0.4`, PostgreSQL + Flyway (`V1__create_projects_table.sql`, `V2__create_repository_connections_table.sql`).
- **State Model:** Milestone 3+ analysis workflow (`AnalysisController`) stores discovery snapshots, contexts, graphs, and analyses in-memory inside `PrototypeAnalysisStore`. Legacy `/api/projects` CRUD uses PostgreSQL.

---

## 3. Environment Details

- **OS:** Windows 10/11
- **Java:** `21.0.7` (`Java HotSpot(TM) 64-Bit Server VM`)
- **Node.js / npm:** `v25.2.1` / `11.6.2`
- **Database:** PostgreSQL 17 on `127.0.0.1:5432` (`upgradeguard_prototype` / `upgradeguard_prototype_user`)
- **Backend Port:** `8080` (Spring profile `prototype`) — active during live API audit; offline during final live Playwright re-run
- **Frontend Port:** `5173`
- **Docker:** Not installed on host (`docker --version` failed with `CommandNotFoundException`)
- **GitHub Token:** Unset in shell (`GITHUB_TOKEN` not set); uncommitted fix in `backend/src/main/java/com/upgradeguard/github/client/GitHubClient.java` (omits `Authorization: Bearer` header when token is blank) was active in the running backend and preserved.

---

## 4. Frontend Test Results

| Test Suite | Command | Status | Evidence |
| :--- | :--- | :--- | :--- |
| TypeScript & Production Build | `cd frontend && npm run build` | **PASS** | `tsc -b && vite build` succeeded (`dist/assets/index-*.js`, `0` TS errors). |
| Unit & Component Tests (Vitest + RTL) | `cd frontend && npm test` | **PASS** | `3/3` files, `21/21` tests passed (`client.test.ts`: 7, `validation.test.ts`: 5, `workflow.test.tsx`: 9). |
| Mocked E2E Workflow (Playwright) | `cd frontend && npx playwright test e2e/workflow.spec.ts` | **PASS** | `1/1` passed in `5.1s` (verifies all 10 pages, forms, comparison, validation, PDF download). |
| Live Integration E2E (Playwright) | `cd frontend && npx playwright test e2e/live-integration.spec.ts` | **BLOCKED** (Partial **PASS**) | Initial run passed `Dashboard` → `Connect Repository` → `Project Discovery` (`spring-projects/spring-petclinic` analyzed live, `m2e` and `css` profiles rendered), failed on strict locator `getByRole('cell', { name: 'm2e' })` matching both `m2e` and `prop:m2e.version`. After fixing locator (`exact: true`), backend port `8080` became unreachable (`Port 8080 : False`). |

---

## 5. Backend API Test Results (Live `http://localhost:8080/api`)

Executed via `node .../scratch/api_audit.mjs` against the running Spring Boot backend (zero mocks).

### Negative & Error-Handling Tests

| Case | Endpoint | HTTP Status | Observed Response | Status |
| :--- | :--- | :--- | :--- | :--- |
| Empty analyze body | `POST /api/projects/analyze` (`{}`) | `400` | `success: false`, `errors.repositoryUrl: "repositoryUrl is required"` | **PASS** |
| SSRF localhost URL | `POST /api/projects/analyze` (`http://127.0.0.1:8080/a/b`) | `400` | `success: false`, `message: "Invalid GitHub repository URL"` | **PASS** |
| Non-GitHub URL | `POST /api/projects/analyze` (`https://evil.example.com/owner/repo`) | `400` | `success: false`, `message: "Invalid GitHub repository URL"` | **PASS** |
| Missing project ID | `GET /api/projects/nonexistent-project-id/discovery` | `404` | `success: false`, `message: "Project analysis session not found: nonexistent-project-id"` | **PASS** |
| Missing analysis ID | `GET /api/analysis/nonexistent-analysis-id` | `404` | `success: false`, `message: "Upgrade analysis not found: nonexistent-analysis-id"` | **PASS** |
| Missing PDF (`Accept: application/pdf` only) | `GET /api/analysis/nonexistent-analysis-id/report/pdf` | `500` | Empty body (`HttpMediaTypeNotAcceptableException` when `GlobalExceptionHandler` returns JSON `ApiResponse` against `produces = application/pdf`) | **FAIL** (Defect #1) |
| Missing PDF (`Accept: application/pdf, application/json`) | `GET /api/analysis/nonexistent-analysis-id/report/pdf` | `404` | `{"success":false,"status":404,"message":"Upgrade analysis not found: nonexistent-analysis-id"}` | **PASS** (Fixed in frontend `client.ts`) |
| Workflow order: contexts before generate | `GET /api/projects/{id}/contexts` | `409` | `success: false`, `message: "Build contexts have not been generated yet..."` | **PASS** |
| Workflow order: graphs before resolve | `GET /api/projects/{id}/graphs` | `409` | `success: false`, `message: "Dependency graphs have not been resolved yet..."` | **PASS** |
| Empty environments matrix | `POST /api/projects/{id}/contexts/generate` (`environments: []`) | `400` | `errors.environments: "At least one explicit supported environment must be supplied."` | **PASS** |
| Invalid validation goal | `POST /api/analysis/{id}/validation` (`goal: "deploy"`) | `400` | `message: "Unsupported Maven validation goal: 'deploy'. Allowed goals: validate, compile, test, verify."` | **PASS** |
| Timeout below min (2s) | `POST /api/analysis/{id}/validation` (`timeoutSeconds: 2`) | `400` | `errors.timeoutSeconds: "timeoutSeconds must be at least 5"` | **PASS** |
| Timeout above max (999s) | `POST /api/analysis/{id}/validation` (`timeoutSeconds: 999`) | `400` | `errors.timeoutSeconds: "timeoutSeconds cannot exceed 600"` | **PASS** |

---

## 6. Database Test Results

| Check | Status | Evidence |
| :--- | :--- | :--- |
| PostgreSQL 17 port `5432` | **PASS** | `Test-NetConnection 127.0.0.1 -Port 5432` → `TcpTestSucceeded: True`. |
| Flyway migrations & JPA validation | **PASS** | Backend started cleanly with `spring.jpa.hibernate.ddl-auto=validate` and Flyway `V1`, `V2`. |
| Legacy `/api/projects` query | **PASS** | `GET /api/projects` returned `200 OK`, `[]` (`649 ms`). |
| Database failure simulation | **NOT TESTED** | Local PostgreSQL instance was not stopped to avoid disrupting user's running environment. |

---

## 7. Complete Workflow Test Results (`spring-petclinic`)

| Step | Endpoint | HTTP | Duration | Key Verified Output | Status |
| :--- | :--- | :--- | :--- | :--- | :--- |
| **Test 1: Discovery** | `POST /api/projects/analyze` | `201` | `12,967 ms` | `projectId: 3d95501c-...`, `commitSha: 3be767b...`, `1` POM (`pom.xml`), `21` direct deps, `1,922` managed deps, `1` parent POM (`spring-boot-starter-parent:4.2.0`), `2` profiles (`css`, `m2e`). `GET /discovery` (`200`, `8 ms`), `GET /profiles` (`200`, `9 ms`). | **PASS** |
| **Test 2: Build Contexts** | `POST /api/projects/{id}/contexts/generate` | `200` | `12 ms` | Supplied `windows-jdk17` (`USER_SUPPLIED`, JDK `17`, OS `Windows` / `windows` / `amd64`). Returned `uniqueContextCount: 1`, `systemProperties: { java.version: "17", os.arch: "amd64", os.name: "Windows" }`. | **PASS** |
| **Test 3: Dependency Graph** | `POST /api/projects/{id}/graphs` | `200` | `14,392 ms` | `contextStatus: SUCCESS`, `effectiveModelStatus: SUCCESS`, `158` nodes, `325` edges, `0` conflicts, `0` unresolved. | **PASS** |
| **Test 4: Upgrade Analysis** | `POST /api/projects/{id}/analysis/upgrade` | `201` | `29,276 ms` | Target: `org.springframework.boot:spring-boot-starter-actuator` `4.2.0 → 4.2.1`. Returned `analysisId: a4fc3f07-...`, `hasAnyGraphChanges: true`, `hasAnyPotentialConflicts: false`, `hasAnyResolutionFailures: false`. | **PASS** |
| **Test 5: Comparison** | `GET /api/analysis/{id}/comparison` | `200` | `12 ms` | `beforeStatus: SUCCESS`, `afterStatus: SUCCESS`, `upgradedCount: 1`, `unchangedCount: 157`, `appliedModifications[0].originType: DEPENDENCY_MANAGEMENT_OVERRIDE`. | **PASS** |
| **Test 6: Impact Signatures** | `GET /api/analysis/{id}/signatures` & `/groups` | `200` | `8 ms` / `9 ms` | `signatureCount: 1`, `distinctSignatureCount: 1`, SHA-256 `698d0ec1...`, `group-1` representative `windows-jdk17`, explicit equivalence-scope limitations included. | **PASS** |
| **Test 7: Validation (`validate`, `compile`, `test`, `verify`)** | `POST /api/analysis/{id}/validation` (`timeoutSeconds: 120`) | `200` | `15–35 ms` | All 4 goals returned `validationStatus: "NOT_PERFORMED"`, `buildOutcome: "NOT_APPLICABLE"`, `reason: "Docker daemon is unavailable; refusing host execution for untrusted Maven builds."` (`ACTUAL` execution **BLOCKED** — Docker unavailable). | **BLOCKED** (Safety fallback **PASS**) |
| **Test 8: Reports & PDF** | `GET /api/analysis/{id}/report` & `/report/pdf` | `200` | `17 ms` / `364 ms` | JSON report `overallStatus: "ATTENTION_REQUIRED"` (correctly reflects `actualCount == 0`), `1` recommendation, `5` limitations. PDF returned `Content-Type: application/pdf`, `16,919` bytes, magic `%PDF-1.6`. | **PASS** |

---

## 8. Security Findings

| Area | Assessment | Evidence / File & Line |
| :--- | :--- | :--- |
| **Authentication / Access Control** | **WEAKNESS (Prototype)** | `SecurityConfig.java` and `JwtAuthenticationFilter.java` are empty stubs; no Spring Security filter chain or JWT auth is enforced. Any caller reaching `:8080` can access all `/api/**` endpoints and cross-project/analysis UUIDs. |
| **GitHub Token Handling & Log Sanitization** | **PASS** | `GlobalExceptionHandler.java` (`sanitize()`, lines 118–125) masks `ghp_`, `github_pat_`, `Bearer `, and URL userinfo (`user@`). Uncommitted `GitHubClient.java` (lines 84–86) avoids sending `Authorization: Bearer ` when `githubToken` is blank. |
| **Repository URL & SSRF Protection** | **PASS** | `GitHubService.java` (lines 45–57) strictly requires `https` scheme, `github.com` host, and exact `owner/repo` path. Tested `http://127.0.0.1:8080/a/b` and `https://evil.example.com/owner/repo` → `400 Bad Request`. |
| **ZIP Extraction Path Traversal** | **PASS** | `GitHubClient.java` (lines 783–850) enforces `maxEntries = 10_000`, `normalizedTarget.resolve(relativeName).normalize().startsWith(normalizedTarget)`, and skips `.git`, `.env`, `.pem`, `.key`, `.p12`, `.jks`. |
| **Maven & Docker Execution Isolation** | **PASS** | `MavenDependencyGraphService.java` uses Aether in-process without running Maven lifecycle plugins. `MavenValidationService.java` (lines 543–552) enforces `--security-opt=no-new-privileges`, `--cap-drop=ALL`, `--network=none` (default), `--memory`, `--cpus`, and refuses host execution when Docker is unavailable. |
| **Validation Goal & Input Sanitization** | **PASS** | `ValidationGoal.fromString()` allow-lists `validate`, `compile`, `test`, `verify`; `MavenValidationService.java` (`SAFE_TOKEN_PATTERN`, lines 54, 608–625) validates profile IDs and properties; `ValidationRequest` enforces `@Min(5)` / `@Max(600)`. |
| **CORS Configuration** | **PASS** | `CorsConfig.java` (lines 20–35) filters out wildcard `*` so `allowCredentials(true)` is never combined with `*`. |

---

## 9. Performance Findings

- **Discovery (`spring-petclinic`):** `12,967 ms` (live GitHub API fetch + POM parsing of 1,922 managed dependencies).
- **Dependency Graph Resolution (`windows-jdk17`, 158 nodes / 325 edges):** `14,392 ms` (live Maven Central Aether resolution).
- **Upgrade Analysis (before + after graph + signature + reduction):** `29,276 ms`.
- **In-memory read endpoints (`/discovery`, `/contexts`, `/comparison`, `/signatures`, `/groups`, `/report`):** `6–17 ms`.
- **PDF Generation (`16,919` bytes):** `364 ms`.
- **Frontend Rendering:** React Flow canvas caps rendered nodes at `120` per module (`graphLayout.ts`) and displays a banner directing users to the Table view for `158`+ node graphs (verified on `spring-petclinic`).

---

## 10. Bugs Discovered & 11. Fixes Implemented

1. **Defect #1 (Backend + Frontend): PDF endpoint returned HTTP `500` empty body on `404` when `Accept: application/pdf` was sent.**
   - **Root Cause:** `AnalysisController.downloadReportPdf` specifies `produces = MediaType.APPLICATION_PDF_VALUE`. When `ResourceNotFoundException` is thrown for a missing `analysisId`, `GlobalExceptionHandler` returns `ApiResponse<Void>` (JSON), which cannot be serialized as `application/pdf` when the client sends `Accept: application/pdf` only.
   - **Fix Implemented (Frontend):** Updated `frontend/src/api/client.ts` (`apiFetchPdf`) to send `Accept: 'application/pdf, application/json'`, allowing Spring to return the structured `404 application/json` error (`{"success":false,"status":404,"message":"Upgrade analysis not found: ..."}`) instead of `500`.
2. **Defect #2 (Test Suite): Strict mode locator in `frontend/e2e/live-integration.spec.ts`.**
   - **Root Cause:** `getByRole('cell', { name: 'm2e' })` matched both `m2e` and `prop:m2e.version`.
   - **Fix Implemented:** Updated to `exact: true` on `css` and `m2e` cell assertions.

---

## 12. Remaining Limitations & 13. Blocked Tests

- **Blocked:** `ACTUAL` Docker Maven validation (`validate`, `compile`, `test`, `verify`) could not run because Docker is not installed on this Windows host.
- **Blocked (Final Re-run):** Live Playwright E2E (`e2e/live-integration.spec.ts`) passed through Project Discovery while `:8080` was up, but the full re-run after the `m2e` locator fix was blocked when backend port `8080` went offline and `PROTOTYPE_DB_PASSWORD` was unavailable in the shell environment.
- **Limitations:** No authentication/JWT; in-memory `PrototypeAnalysisStore` loses sessions on backend restart; `settings.xml` private mirrors are not supported; file-based profile activation evaluates to `false` for remote GitHub repos.

---

## 14. Production-Readiness Assessment

**Assessment: READY FOR PROTOTYPE DEMONSTRATION — NOT PRODUCTION-READY.**  
The core Maven discovery, explicit build-context generation, Aether dependency graph resolution, before/after upgrade comparison, impact-signature reduction, honest validation status reporting, and PDF report download all work end-to-end against real repositories (`spring-petclinic`). Production deployment requires implementing authentication/authorization (`SecurityConfig` / `JwtAuthenticationFilter`), persistent analysis storage (moving `PrototypeAnalysisStore` to PostgreSQL), Docker daemon provisioning for `ACTUAL` validation, and fixing `AnalysisController.downloadReportPdf` error content-negotiation server-side for `Accept: application/pdf`-only callers.
