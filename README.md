# UpgradeGuard Prototype

UpgradeGuard is a full-stack prototype for analyzing Maven dependency upgrade impact across explicit build environments (JDK, OS, properties, and Maven profiles), computing canonical SHA-256 impact signatures, reducing redundant build contexts, running isolated representative validation, and generating consolidated analysis reports (including backend-rendered PDF reports).

> **Prototype Disclaimer:** This repository is a working prototype, **not** a production-secure deployment. Authentication/JWT is not enabled, and discovery/analysis sessions are stored in memory inside `PrototypeAnalysisStore` (restarting the backend clears active sessions).

---

## Repository Structure

```text
upgradeguard-prototype/
├── backend/                 # Spring Boot 4.2, Java 21, Maven backend API
└── frontend/                # React 19, TypeScript, Vite, Tailwind CSS dashboard
    ├── e2e/                 # Playwright end-to-end tests
    ├── src/
    │   ├── api/             # Centralized fetch client, typed endpoints, TanStack Query hooks
    │   ├── components/      # Layout shell, accessible UI primitives, status badges, React Flow graph viewer
    │   ├── context/         # Session history context & light/dark theme context
    │   ├── pages/           # Dashboard, Connect, Discovery, Contexts, Graphs, Upgrade, Overview, Comparison, Signatures, Validation, Report
    │   ├── test/            # Vitest & React Testing Library unit/component tests + shared fixtures
    │   ├── types/           # TypeScript interfaces derived directly from backend Java DTOs
    │   └── utils/           # Zod validation schemas, formatting, and class-name helpers
    └── .env.example
```

---

## Frontend Architecture

- **Framework:** React 19 + TypeScript + Vite
- **Routing:** React Router v7 with both top-level shortcuts and project/analysis-scoped routes
- **API State:** TanStack Query v5 with centralized typed client (`src/api/client.ts` and `src/api/endpoints.ts`)
- **Forms & Validation:** React Hook Form + Zod schemas matching backend Bean Validation constraints
- **Styling:** Tailwind CSS v4 with light/dark theme support
- **Graph Visualization:** React Flow (`@xyflow/react`) with deterministic layered layout, zoom/pan controls, legend, change highlighting, large-graph performance cap, and an alternative searchable table view
- **Testing:** Vitest + React Testing Library + Playwright

---

## Prerequisites

- **Java 21** (for backend)
- **Maven Wrapper** (`backend/mvnw.cmd` on Windows, `backend/mvnw` on Linux/macOS)
- **Node.js 20+** and **npm 10+** (for frontend)
- **Docker Desktop** *(optional)* — required only for PostgreSQL persistence on legacy `/api/projects` CRUD endpoints and for `ACTUAL` isolated Maven container validation

---

## Environment Variables

### Frontend (`frontend/.env`)

Copy the example file:

```powershell
Copy-Item frontend\.env.example frontend\.env
```

| Variable | Description | Default |
| :--- | :--- | :--- |
| `VITE_API_BASE_URL` | Base URL for the UpgradeGuard Spring Boot REST API | `http://localhost:8080/api` |

> Never commit `.env` or any file containing secrets. Only `.env.example` is tracked.

### Backend

See [`backend/API_INTEGRATION.md`](backend/API_INTEGRATION.md) for backend environment variables (`GITHUB_TOKEN`, `PROTOTYPE_DB_URL`, `PROTOTYPE_DB_USERNAME`, `PROTOTYPE_DB_PASSWORD`, `upgradeguard.cors.allowed-origins`).

---

## Installation & Running Locally

### 1. Run the Backend (`http://localhost:8080/api`)

From the `backend/` directory:

```powershell
cd backend
# Optional: start isolated prototype PostgreSQL container if running with DB enabled
# $env:PROTOTYPE_POSTGRES_PASSWORD="change_me"
# docker compose -f compose.prototype.yml up -d

.\mvnw.cmd spring-boot:run "-Dspring-boot.run.profiles=prototype"
```

### 2. Install & Run the Frontend (`http://localhost:5173`)

From the `frontend/` directory:

```powershell
cd frontend
npm install
npm run dev
```

Open `http://localhost:5173` in your browser.

### 3. Production Build

```powershell
cd frontend
npm run build
```

---

## Running Tests

### Frontend Unit & Component Tests (Vitest + React Testing Library)

```powershell
cd frontend
npm test
```

### Frontend End-to-End Tests (Playwright)

Install Playwright Chromium once if not already present:

```powershell
cd frontend
npx playwright install chromium
npm run test:e2e
```

> **Note:** The default Playwright suite (`e2e/workflow.spec.ts`) uses mocked API responses to verify the complete 12-step UI workflow independently of live GitHub, Maven Central, or Docker access. It is **not** a substitute for live backend integration testing.

### Backend Tests (Maven)

```powershell
cd backend
.\mvnw.cmd test
```

---

## Supported Application Workflow

1. **Dashboard (`/`)** — Overview, workflow step links, active project/analysis session IDs, recent history.
2. **Connect Repository (`/connect`)** — `POST /api/projects/analyze` with GitHub URL validation.
3. **Project Discovery (`/projects/:projectId/discovery`)** — `GET /api/projects/{projectId}/discovery` & `/profiles` (POMs, parents, direct/managed deps, BOMs, profiles, diagnostics).
4. **Build Contexts (`/projects/:projectId/contexts`)** — Explicit environment matrix editor (add/edit/remove environments, global profile include/exclude) → `POST /api/projects/{projectId}/contexts/generate` & `GET /contexts`. No silent default environments are ever invented.
5. **Dependency Graphs (`/projects/:projectId/graphs`)** — `POST /api/projects/{projectId}/graphs` & `GET /graphs` with React Flow visualization and searchable table fallback.
6. **Upgrade Analysis (`/projects/:projectId/upgrade`)** — Upgrade proposal form → `POST /api/projects/{projectId}/analysis/upgrade` (navigates to analysis overview).
7. **Analysis Overview (`/analysis/:analysisId`)** — `GET /api/analysis/{analysisId}` & `/report` displaying exact overall status (`READY_FOR_REVIEW`, `ATTENTION_REQUIRED`, `VALIDATION_FAILED`, `INCOMPLETE_RESOLUTION`), origins, diagnostics, limitations, and recommendations.
8. **Dependency Comparison (`/analysis/:analysisId/comparison`)** — `GET /api/analysis/{analysisId}/comparison` with search, category filter, sorting, expandable details, and before/after React Flow graph views.
9. **Impact Signatures (`/analysis/:analysisId/signatures`)** — `GET /api/analysis/{analysisId}/signatures` & `/groups` showing SHA-256 hashes, payloads, equivalence groups, representatives, and reduction metrics.
10. **Validation (`/analysis/:analysisId/validation`)** — `POST /api/analysis/{analysisId}/validation` supporting `validate`, `compile`, `test`, `verify` and timeout `5–600s`. Strictly distinguishes `ACTUAL`, `SIMULATED`, and `NOT_PERFORMED`.
11. **Reports (`/analysis/:analysisId/report`)** — `GET /api/analysis/{analysisId}/report` and real backend PDF download via `GET /api/analysis/{analysisId}/report/pdf`.

---

## Known Limitations

- **In-memory session storage:** Restarting the backend clears all discovery snapshots, contexts, graphs, and upgrade analyses.
- **No authentication / JWT:** Intended for local prototype demonstrations only.
- **Explicit build contexts required:** Empty environment matrices are rejected by both frontend and backend (`HTTP 400`).
- **Docker dependency for `ACTUAL` validation:** Without Docker daemon access, validation returns `NOT_PERFORMED` (or `SIMULATED` only when explicitly opted in).
- **Large graphs:** The React Flow canvas renders up to 120 nodes per module graph for performance and directs users to the Table view for complete node inspection.
- **Backend CORS:** Ensure `upgradeguard.cors.allowed-origins` includes the frontend origin (default includes `http://localhost:5173`).

---

## Troubleshooting

- **Network error connecting to backend:** Confirm the Spring Boot backend is running on `http://localhost:8080` and `VITE_API_BASE_URL` matches `http://localhost:8080/api`.
- **HTTP 409 Conflict on Build Contexts or Graphs:** Generate build contexts before resolving dependency graphs or running upgrade analysis.
- **HTTP 404 on existing project/analysis ID after reload:** The backend may have restarted and cleared `PrototypeAnalysisStore`; re-connect the repository to start a new session.
- **Validation always returns `NOT_PERFORMED`:** Docker Desktop is required for isolated container execution (`ACTUAL`). Check the status reason displayed on the Validation page.
