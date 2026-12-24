# UpgradeGuard Prototype — REST API Integration Guide

This document describes the backend REST API for the React frontend team.

- **Base URL:** `http://localhost:8080/api`
- **Format:** JSON (`Content-Type: application/json`)
- **CORS:** Enabled for `/api/**` with configurable allowed origins (`upgradeguard.cors.allowed-origins`, defaulting to `http://localhost:5173,http://localhost:3000`). Wildcard `*` is never combined with credentials.

---

## 1. Backend Startup & Environment Variables

### Prerequisites
- Java `21`
- Maven Wrapper (`.\mvnw.cmd` on Windows, `./mvnw` on Linux/macOS)
- Docker Desktop (optional — only needed when using PostgreSQL persistence for `/api/projects` CRUD)

### Prototype Database Setup (Isolated)
The prototype ships with dedicated isolated database configuration so it never touches the original product database:

- Container: `upgradeguard-prototype-db`
- Database: `upgradeguard_prototype`
- Port: `127.0.0.1:5434`

```powershell
$env:PROTOTYPE_POSTGRES_PASSWORD="change_me"
docker compose -f compose.prototype.yml up -d
```

### Environment Variables
| Variable | Purpose | Default |
| :--- | :--- | :--- |
| `GITHUB_TOKEN` | Optional GitHub personal access token (recommended to avoid low unauthenticated rate limits) | *(empty)* |
| `PROTOTYPE_DB_URL` | PostgreSQL JDBC URL when running with `prototype` Spring profile | `jdbc:postgresql://localhost:5434/upgradeguard_prototype` |
| `PROTOTYPE_DB_USERNAME` | PostgreSQL username | `upgradeguard_prototype_user` |
| `PROTOTYPE_DB_PASSWORD` | PostgreSQL password | *(required when DB enabled)* |
| `upgradeguard.cors.allowed-origins` | Comma-separated allowed React dev origins | `http://localhost:5173,http://localhost:3000` |
| `upgradeguard.resolver.local-repo` | Local Maven cache directory used by Aether | `<java.io.tmpdir>/upgradeguard-prototype-m2` |

### Start Backend
```powershell
.\mvnw.cmd spring-boot:run "-Dspring-boot.run.profiles=prototype"
```

---

## 2. Standard Response Envelope (`ApiResponse<T>`)

All Milestone 3 analysis endpoints wrap responses in a consistent JSON envelope:

```json
{
  "success": true,
  "status": 200,
  "message": "Human-readable status message.",
  "data": {},
  "diagnostics": [],
  "errors": {},
  "timestamp": "2026-12-24T12:30:00Z"
}
```

### Error Status Codes
| Code | Meaning |
| :--- | :--- |
| `200` | Successful retrieval or synchronous action |
| `201` | Resource created (`POST /api/projects/analyze`, `POST /api/projects/{projectId}/analysis/upgrade`) |
| `400` | Validation error, malformed JSON, empty environment matrix, or invalid Maven coordinate |
| `404` | `projectId` or `analysisId` not found |
| `409` | Workflow step called out of order (e.g., `GET /contexts` before `POST /contexts/generate`) |
| `422` | Valid request structure, but repository is unsupported (e.g., no root/module Maven `pom.xml` files) |
| `502` | Upstream GitHub or Maven I/O processing failure |
| `500` | Unexpected internal error (sanitized; never leaks stack traces or tokens) |

---

## 3. End-to-End Workflow Order

1. **`POST /api/projects/analyze`** → Submit GitHub repository URL, get `projectId`, parsed dependencies, managed dependencies, imported BOMs, parent POMs, and discovered Maven profiles.
2. **`GET /api/projects/{projectId}/discovery`** / **`GET /api/projects/{projectId}/profiles`** → Re-fetch discovery or profiles.
3. **`POST /api/projects/{projectId}/contexts/generate`** → Supply an **explicit** supported-environment matrix (no silent defaults!).
4. **`POST /api/projects/{projectId}/graphs`** → Resolve context-specific effective models and transitive dependency graphs via Apache Maven Resolver (`1.9.24`).
5. **`POST /api/projects/{projectId}/analysis/upgrade`** → Propose a dependency version upgrade and run before/after analysis, impact signature generation, and context reduction. Returns `analysisId`.
6. **`GET /api/analysis/{analysisId}`** → Full analysis result.
7. **`GET /api/analysis/{analysisId}/comparison`** → Added, removed, upgraded, downgraded, unchanged dependencies, relationship changes, and potential conflicts.
8. **`GET /api/analysis/{analysisId}/signatures`** → Canonical SHA-256 impact signatures + structured payloads.
9. **`GET /api/analysis/{analysisId}/groups`** → Context groups, deterministic representatives, reduction count, and reduction percentage.
10. **`POST /api/analysis/{analysisId}/validation`** → Validate representative contexts in isolated Docker containers (`ACTUAL`, `SIMULATED`, or `NOT_PERFORMED`).
11. **`GET /api/analysis/{analysisId}/report`** → Retrieve the consolidated final report structured for React dashboard rendering.

---

## 4. Endpoint Reference

### 4.1 Submit Repository for Discovery
`POST /api/projects/analyze` → `201 Created`

**Request:**
```json
{
  "repositoryUrl": "https://github.com/example/demo-maven",
  "name": "Demo Maven App",
  "description": "Faculty demonstration repository"
}
```

**Response (`data`):**
```json
{
  "projectId": "7f6c9a2e-...",
  "name": "Demo Maven App",
  "description": "Faculty demonstration repository",
  "repositoryUrl": "https://github.com/example/demo-maven",
  "owner": "example",
  "repository": "demo-maven",
  "defaultBranch": "main",
  "commitSha": "abc123",
  "analyzedAt": "2026-12-24T12:30:00Z",
  "detectedFiles": [
    {
      "fileName": "pom.xml",
      "filePath": "pom.xml",
      "downloadUrl": "https://raw.githubusercontent.com/example/demo-maven/main/pom.xml",
      "buildTool": "MAVEN",
      "role": "ROOT_BUILD"
    }
  ],
  "mavenPomFiles": ["pom.xml"],
  "parentPoms": [],
  "directDependencies": [],
  "managedDependencies": [],
  "importedBoms": [],
  "profiles": [
    {
      "sourceFile": "pom.xml",
      "profileId": "linux-only",
      "activationPresent": true,
      "activeByDefault": false,
      "jdk": null,
      "osName": null,
      "osFamily": "unix",
      "osArch": null,
      "osVersion": null,
      "propertyName": null,
      "propertyValue": null,
      "propertyNameNegated": false,
      "propertyValueNegated": false,
      "fileExists": null,
      "fileMissing": null
    }
  ],
  "diagnostics": []
}
```

### 4.2 Retrieve Discovery / Profiles
- `GET /api/projects/{projectId}/discovery` → `200 OK` (`data`: `ProjectDiscoveryResponse`)
- `GET /api/projects/{projectId}/profiles` → `200 OK` (`data`: `{ projectId, profileCount, profiles }`)

### 4.3 Generate Build Contexts (Explicit Matrix Required)
`POST /api/projects/{projectId}/contexts/generate` → `200 OK`

> Empty or missing `environments` is rejected with `400 Bad Request`. The backend never invents default environments.

**Request:**
```json
{
  "environments": [
    {
      "environmentId": "linux-21",
      "jdkVersion": "21.0.8",
      "osName": "Linux",
      "osFamily": null,
      "osArch": "amd64",
      "osVersion": "6.8.0",
      "systemProperties": {},
      "userProperties": { "env": "production" },
      "explicitlyActiveProfiles": [],
      "explicitlyInactiveProfiles": [],
      "origin": "USER_SUPPLIED"
    },
    {
      "environmentId": "win-21",
      "jdkVersion": "21.0.8",
      "osName": "Windows 11",
      "osFamily": null,
      "osArch": "amd64",
      "osVersion": "10.0",
      "systemProperties": {},
      "userProperties": {},
      "explicitlyActiveProfiles": [],
      "explicitlyInactiveProfiles": [],
      "origin": "USER_SUPPLIED"
    }
  ],
  "globalActiveProfiles": [],
  "globalInactiveProfiles": []
}
```

**Response (`data`):**
```json
{
  "projectId": "7f6c9a2e-...",
  "contexts": [
    {
      "contextId": "linux-21",
      "jdkVersion": "21.0.8",
      "osName": "Linux",
      "osFamily": "unix",
      "osArch": "amd64",
      "osVersion": "6.8.0",
      "systemProperties": {
        "java.version": "21.0.8",
        "os.arch": "amd64",
        "os.name": "Linux",
        "os.version": "6.8.0"
      },
      "userProperties": { "env": "production" },
      "explicitlyActiveProfiles": [],
      "explicitlyInactiveProfiles": [],
      "activeProfiles": ["linux-only"],
      "deactivatedProfiles": [],
      "origin": "USER_SUPPLIED"
    }
  ],
  "activeProfileDefinitionsByContextId": {},
  "requestedEnvironmentCount": 2,
  "uniqueContextCount": 2,
  "duplicateCount": 0,
  "notes": []
}
```

- `GET /api/projects/{projectId}/contexts` → `200 OK` (or `409 Conflict` if not generated yet)

### 4.4 Resolve Context-Specific Transitive Dependency Graphs
- `POST /api/projects/{projectId}/graphs` → `200 OK`
- `GET /api/projects/{projectId}/graphs` → `200 OK` (or `409 Conflict` if not resolved yet)

**Request (optional body):**
```json
{
  "contextIds": ["linux-21", "win-21"],
  "mavenCentralEnabled": true,
  "allowPomRepositories": true,
  "offline": false
}
```

**Response (`data`):** `{ projectId, contextCount, graphs: [{ contextId, status, effectiveModelStatus, activeProfileIds, moduleGraphs, diagnostics, failureReason }] }`
- `status` is one of `SUCCESS`, `PARTIAL`, or `FAILED`.

### 4.5 Run Before/After Dependency Upgrade Analysis
`POST /api/projects/{projectId}/analysis/upgrade` → `201 Created`

**Request:**
```json
{
  "groupId": "com.fasterxml.jackson.core",
  "artifactId": "jackson-databind",
  "currentVersion": "2.18.2",
  "proposedVersion": "2.18.3",
  "type": "jar",
  "classifier": "",
  "contextIds": [],
  "mavenCentralEnabled": true,
  "allowPomRepositories": true,
  "offline": false
}
```

**Response (`data`):**
```json
{
  "analysisId": "b91d4f1a-...",
  "projectId": "7f6c9a2e-...",
  "repositoryUrl": "https://github.com/example/demo-maven",
  "analyzedAt": "2026-12-24T12:31:00Z",
  "proposal": {
    "groupId": "com.fasterxml.jackson.core",
    "artifactId": "jackson-databind",
    "currentVersion": "2.18.2",
    "proposedVersion": "2.18.3",
    "type": "jar",
    "classifier": ""
  },
  "contextCount": 3,
  "distinctSignatureCount": 2,
  "reductionCount": 1,
  "reductionPercentage": 33.33,
  "hasAnyGraphChanges": true,
  "hasAnyPotentialConflicts": false,
  "hasAnyResolutionFailures": false,
  "comparisons": [],
  "signatures": [],
  "reduction": {
    "originalContextCount": 3,
    "distinctSignatureCount": 2,
    "groupCount": 2,
    "representativeContextCount": 2,
    "reductionCount": 1,
    "reductionPercentage": 33.33,
    "groups": [],
    "limitations": []
  }
}
```

### 4.6 Retrieve Analysis Sub-Views
- `GET /api/analysis/{analysisId}` → Full `UpgradeAnalysisResponse`
- `GET /api/analysis/{analysisId}/comparison` → `{ analysisId, projectId, proposal, comparisons }` where each comparison explicitly separates:
  - `addedDependencies`
  - `removedDependencies`
  - `upgradedDependencies`
  - `downgradedDependencies`
  - `otherVersionOrScopeChanges`
  - `unchangedDependencyCoordinates`
  - `relationshipChanges`
  - `potentialConflicts` (mediation conflicts only — NOT every version difference!)
  - `resolvedConflicts`
  - `beforeUnresolvedArtifacts` / `afterUnresolvedArtifacts`
  - `appliedModifications` (exact upgrade origin & XML edit record)
- `GET /api/analysis/{analysisId}/signatures` → `{ analysisId, projectId, signatureCount, distinctSignatureCount, signatures }`
- `GET /api/analysis/{analysisId}/groups` → `{ analysisId, projectId, reduction }`

### 4.7 Trigger Representative-Context Validation
`POST /api/analysis/{analysisId}/validation` → `200 OK`

Only representative contexts selected by `ContextReductionService` are validated. Allowed goals: `validate`, `compile`, `test` (default), `verify`. Arbitrary commands are rejected with `400 Bad Request`.

**Request (optional body):**
```json
{
  "goal": "test",
  "timeoutSeconds": 120,
  "simulateWhenUnavailable": false,
  "networkIsolated": true
}
```

**Response (`data`):**
```json
{
  "analysisId": "b91d4f1a-...",
  "projectId": "7f6c9a2e-...",
  "validatedAt": "2026-12-24T12:35:00Z",
  "summary": {
    "totalRepresentatives": 2,
    "actualCount": 0,
    "simulatedCount": 0,
    "notPerformedCount": 2,
    "passedCount": 0,
    "failedCount": 0,
    "timedOutCount": 0,
    "results": [
      {
        "contextId": "linux-21",
        "groupId": "group-1",
        "signatureHash": "...",
        "memberContextIds": ["linux-21", "mac-21"],
        "validationStatus": "NOT_PERFORMED",
        "buildOutcome": "NOT_APPLICABLE",
        "goal": "test",
        "command": null,
        "jdkVersion": "21.0.8",
        "mavenVersion": "3.9.11",
        "osName": "Linux",
        "activeProfiles": ["linux-only"],
        "inactiveProfiles": [],
        "exitCode": null,
        "timedOut": false,
        "stdout": "",
        "stderr": "",
        "reason": "Docker daemon is unavailable; refusing host execution for untrusted Maven builds.",
        "limitations": []
      }
    ]
  }
}
```

**Validation Status Semantics:**
- `ACTUAL`: Maven genuinely ran inside an isolated Docker container (`--rm`, `--cap-drop=ALL`, `--security-opt=no-new-privileges`, `--memory`, `--cpus`, `--network=none` by default, no host `~/.m2` or secrets mounted).
- `SIMULATED`: Static-analysis estimate only (returned only when Docker is unavailable and `simulateWhenUnavailable=true`).
- `NOT_PERFORMED`: Validation could not safely run (e.g., Docker unavailable, disabled, or unsafe characters). Never reported as `SUCCESS`.

### 4.8 Retrieve Final Consolidated Report
`GET /api/analysis/{analysisId}/report` → `200 OK`

Returns a structured JSON report organized into independent dashboard sections:
- `overallStatus`: `READY_FOR_REVIEW`, `ATTENTION_REQUIRED`, `VALIDATION_FAILED`, or `INCOMPLETE_RESOLUTION`
- `project`: Repository metadata (`name`, `description`, `repositoryUrl`, `owner`, `repository`, `defaultBranch`, `commitSha`)
- `proposal` & `upgradeOrigins`: Target upgrade and exact POM/property/BOM modification records
- `dependencyGraphs`: `{ beforeGraphs, afterGraphs }`
- `comparisons`: Added, removed, upgraded, downgraded, unchanged dependencies, relationship changes, and potential conflicts
- `signatures` & `reduction`: Impact signatures, context groups, selected representatives, and reduction percentage
- `validationSummary`: `ACTUAL`, `SIMULATED`, and `NOT_PERFORMED` counts + per-representative results
- `diagnostics`, `knownLimitations`, and `recommendations`

### 4.9 Download Professional PDF Report
`GET /api/analysis/{analysisId}/report/pdf` → `200 OK`

Generates and downloads a multi-page A4 technical PDF report (`application/pdf`) built directly from the consolidated analysis report (`FinalAnalysisReportResponse`), discovery snapshot, and build contexts.

**Example HTTP Request:**
```http
GET /api/analysis/a1b2c3d4-e5f6-7890-abcd-ef1234567890/report/pdf HTTP/1.1
Host: localhost:8080
Accept: application/pdf
```

**Expected Response Headers:**
```http
HTTP/1.1 200 OK
Content-Type: application/pdf
Content-Disposition: attachment; filename="UpgradeGuard_Analysis_a1b2c3d4-e5f6-7890-abcd-ef1234567890.pdf"
Content-Length: 48210
```

**Error Responses:**
- `404 Not Found` (`application/json`): Analysis ID does not exist in `PrototypeAnalysisStore`:
  ```json
  {
    "success": false,
    "status": 404,
    "error": "Not Found",
    "message": "Upgrade analysis not found: missing-id",
    "timestamp": "2026-12-24T15:00:00Z"
  }
  ```
- `500 Internal Server Error` (`application/json`): Unexpected PDF rendering failure (no stack traces or credentials exposed).

**React Frontend Download Example:**
```javascript
async function downloadPdfReport(analysisId) {
  const response = await fetch(`${API_BASE_URL}/api/analysis/${encodeURIComponent(analysisId)}/report/pdf`, {
    method: 'GET',
    headers: { Accept: 'application/pdf' }
  });

  if (!response.ok) {
    const err = await response.json().catch(() => ({ message: 'PDF download failed' }));
    throw new Error(err.message || `HTTP ${response.status}`);
  }

  const blob = await response.blob();
  const url = window.URL.createObjectURL(blob);
  const link = document.createElement('a');
  link.href = url;
  link.download = `UpgradeGuard_Analysis_${analysisId}.pdf`;
  document.body.appendChild(link);
  link.click();
  link.remove();
  window.URL.revokeObjectURL(url);
}
```

**PDF Report Structure & Visualizations:**
The generated PDF contains 9 structured sections with running headers/footers (`Page X of Y`):
1. **Cover & Executive Summary:** Product heading, repository URL, commit SHA, analysis ID/date, target upgrade coordinates, overall status, executive summary, KPI summary cards, and **Validation Outcome Chart**.
2. **Project & Dependency Overview:** Repository metadata, discovered Maven POM modules, direct/managed/BOM dependencies, and discovered Maven profiles.
3. **Build Context Analysis:** Supported build contexts table (Context ID, JDK, OS, active profiles, resolution status) and **Build-Context Distribution Chart** (by JDK & OS).
4. **Before-and-After Dependency Graph Analysis:** Directed **Before/After Dependency Graph Visualization** (solid arrows = direct, dashed = transitive, colour-coded added/removed/modified/conflict nodes with legend; capped cleanly for large graphs) plus detailed graph summary tables.
5. **Upgrade Impact Analysis:** Context-specific comparison tables (added, removed, upgraded, downgraded dependencies), potential conflicts with evidence, and resolution diagnostics.
6. **Impact Signature Analysis:** Per-context SHA-256 impact signature, generation status, and **Impact Signature Grouping Chart**, explicitly noting equivalence is scoped to captured dependency-impact dimensions.
7. **Coverage-Preserving Build-Context Reduction:** **Context Reduction Comparison Chart** (original contexts vs. distinct signatures vs. selected representatives vs. avoided redundant validations + reduction percentage) and signature-group representative mapping table.
8. **Maven Validation Results:** Per-representative validation execution table distinguishing `ACTUAL`, `SIMULATED`, and `NOT_PERFORMED` outcomes, durations, exit codes, and failure diagnostics.
9. **Final Recommendations & Limitations:** Actionable next steps derived from report data, unresolved artifacts, and a methodology & limitations statement.

### 4.10 Existing Preserved Endpoints
- `POST / GET / GET {id} / PUT {id} / DELETE {id}` `/api/projects` (PostgreSQL CRUD)
- `POST / GET` `/api/projects/{projectId}/repositories`
- `GET` `/api/github/repository?url=...`
- `GET` `/api/github/repository/files?url=...`
- `GET` `/api/dependencies/discover?repositoryUrl=...`
- `GET` `/api/dependencies/discover/contents?repositoryUrl=...`
- `GET` `/api/dependencies/parse?repositoryUrl=...`

---

## 5. Known Limitations (Milestone 3)

1. **In-memory prototype session store:** `PrototypeAnalysisStore` keeps discovery snapshots, contexts, graphs, and upgrade analyses in memory so the demo works without requiring PostgreSQL. Restarting the backend clears session state.
2. **No `settings.xml` support:** Private mirrors/credentials are not loaded; Maven Central and valid POM `<repositories>` (excluding disallowed `file://` URLs) are supported.
3. **File-based profile activation:** Returns `false` for remote GitHub repositories because only POM files are fetched (not the full checked-out workspace).
4. **Signature equivalence scope:** Identical signatures establish equivalence *only* across the captured dependency-graph dimensions, not full build/runtime equivalence.
5. **Representative validation scope & complete-source guarantee:** Representative validation is a cost-reduction selection strategy and does not prove every member context in a group will pass. Before running Docker `compile`/`test`/`verify`, the backend materializes the complete GitHub repository archive pinned at the exact `commitSha` from discovery (preserving all multi-module `pom.xml`, `src/main`, `src/test`, and `resources` files while excluding `.git`, `.env`, and private key files). If the archive cannot be retrieved or contains no source/test files for a non-`pom` project, validation is rejected as `NOT_PERFORMED` rather than reporting a POM-only build as source validation.
