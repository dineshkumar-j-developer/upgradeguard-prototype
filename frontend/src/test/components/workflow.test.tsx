import React from 'react';
import { render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { describe, expect, it, vi } from 'vitest';
import { SessionProvider } from '../../context/SessionContext';
import { ThemeProvider } from '../../context/ThemeContext';
import { ValidationRunProvider } from '../../context/ValidationRunContext';
import { DashboardPage } from '../../pages/DashboardPage';
import { ConnectRepositoryPage } from '../../pages/ConnectRepositoryPage';
import { DiscoveryPage } from '../../pages/DiscoveryPage';
import { BuildContextsPage } from '../../pages/BuildContextsPage';
import { UpgradeAnalysisPage } from '../../pages/UpgradeAnalysisPage';
import { AnalysisOverviewPage } from '../../pages/AnalysisOverviewPage';
import { ComparisonPage } from '../../pages/ComparisonPage';
import { ValidationPage } from '../../pages/ValidationPage';
import { ReportPage } from '../../pages/ReportPage';
import { DependencyGraphView } from '../../components/graph/DependencyGraphView';
import { ValidationStatusBadge } from '../../components/status/StatusBadge';
import { InfoTip } from '../../components/ui/Tooltip';
import { ExpandableSection } from '../../components/ui/ExpandableSection';
import { ErrorState } from '../../components/ui/Feedback';
import { ApiError } from '../../api/client';
import {
  mockAnalysis,
  mockComparisonResponse,
  mockContexts,
  mockDiscovery,
  mockGraphs,
  mockProfiles,
  mockReport,
  mockValidationResponse,
  wrapEnvelope,
} from '../fixtures';

function renderWithProviders(ui: React.ReactElement, initialEntries = ['/']) {
  const queryClient = new QueryClient({
    defaultOptions: {
      queries: { retry: false },
    },
  });

  return render(
    <QueryClientProvider client={queryClient}>
      <ThemeProvider>
        <SessionProvider>
          <ValidationRunProvider>
            <MemoryRouter initialEntries={initialEntries}>{ui}</MemoryRouter>
          </ValidationRunProvider>
        </SessionProvider>
      </ThemeProvider>
    </QueryClientProvider>,
  );
}

function jsonResponse(payload: unknown, status = 200) {
  return new Response(JSON.stringify(payload), {
    status,
    headers: { 'Content-Type': 'application/json' },
  });
}

describe('UpgradeGuard pages & components', () => {
  it('validates and submits the Connect Repository form', async () => {
    const user = userEvent.setup();
    const fetchMock = vi.spyOn(globalThis, 'fetch').mockImplementation(async (input) => {
      if (String(input).includes('/validation/runs/active')) {
        return jsonResponse(wrapEnvelope([]));
      }
      return jsonResponse(wrapEnvelope(mockDiscovery, 201, 'Repository discovery completed.'), 201);
    });

    renderWithProviders(<ConnectRepositoryPage />);

    await user.click(screen.getByRole('button', { name: /analyze repository/i }));
    expect(await screen.findByText(/repository url is required/i)).toBeInTheDocument();

    await user.type(
      screen.getByLabelText(/github repository url/i),
      'https://github.com/example/demo-maven',
    );
    await user.click(screen.getByRole('button', { name: /analyze repository/i }));

    expect(await screen.findByText(/repository discovery completed/i)).toBeInTheDocument();
    expect(screen.getByText(/proj-1234/)).toBeInTheDocument();
    expect(fetchMock).toHaveBeenCalledWith(
      expect.stringContaining('/projects/analyze'),
      expect.objectContaining({ method: 'POST' }),
    );
  });

  it('renders Discovery page dependencies and profiles from backend', async () => {
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (input) => {
      const url = String(input);
      if (url.includes('/profiles')) return jsonResponse(wrapEnvelope(mockProfiles));
      return jsonResponse(wrapEnvelope(mockDiscovery));
    });

    renderWithProviders(
      <Routes>
        <Route path="/projects/:projectId/discovery" element={<DiscoveryPage />} />
      </Routes>,
      ['/projects/proj-1234/discovery'],
    );

    expect(await screen.findByText('com.fasterxml.jackson.core:jackson-databind')).toBeInTheDocument();
    expect(screen.getByText('Demo Maven App')).toBeInTheDocument();
    expect(screen.getByText('abc123def4567890')).toBeInTheDocument();
  });

  it('requires explicit environments on Build Contexts page before generating', async () => {
    const user = userEvent.setup();
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (input, init) => {
      const url = String(input);
      if (url.includes('/contexts/generate') && init?.method === 'POST') {
        return jsonResponse(wrapEnvelope(mockContexts));
      }
      if (url.includes('/profiles')) return jsonResponse(wrapEnvelope(mockProfiles));
      return jsonResponse(
        { success: false, status: 409, message: 'No contexts generated yet.', data: null, diagnostics: [], errors: {}, timestamp: '2026-12-25T07:00:00Z' },
        409,
      );
    });

    renderWithProviders(
      <Routes>
        <Route path="/projects/:projectId/contexts" element={<BuildContextsPage />} />
      </Routes>,
      ['/projects/proj-1234/contexts'],
    );

    // Attempt generate with empty matrix
    await user.click(await screen.findByRole('button', { name: /generate contexts/i }));
    expect(await screen.findByText(/never invents a default environment matrix/i)).toBeInTheDocument();

    // Add explicit environment
    await user.click(screen.getByRole('button', { name: /add environment/i }));
    const dialog = screen.getByRole('dialog');
    await user.type(within(dialog).getByLabelText(/environment id/i), 'linux-21');
    await user.type(within(dialog).getByLabelText(/jdk version/i), '21.0.8');
    await user.click(within(dialog).getByRole('button', { name: /^add environment$/i }));

    await user.click(screen.getByRole('button', { name: /generate contexts/i }));
    expect(await screen.findByText(/generated build contexts/i)).toBeInTheDocument();
    expect(screen.getAllByText('linux-21').length).toBeGreaterThan(0);
  });

  it('renders DependencyGraphView table view with actual backend nodes', async () => {
    const user = userEvent.setup();
    const graph = mockGraphs.graphs[0].moduleGraphs[0];
    renderWithProviders(<DependencyGraphView graph={graph} title="Root Module" />);

    await user.click(screen.getByRole('button', { name: /table/i }));
    expect(await screen.findByText('com.fasterxml.jackson.core:jackson-databind')).toBeInTheDocument();
    expect(screen.getByText('2.18.2')).toBeInTheDocument();
  });

  it('submits Upgrade Proposal form and navigates to Analysis Overview', async () => {
    const user = userEvent.setup();
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (input, init) => {
      const url = String(input);
      if (url.includes('/analysis/upgrade') && init?.method === 'POST') {
        return jsonResponse(wrapEnvelope(mockAnalysis, 201), 201);
      }
      if (url.includes('/report')) return jsonResponse(wrapEnvelope(mockReport));
      if (url.includes('/analysis/analysis-5678')) return jsonResponse(wrapEnvelope(mockAnalysis));
      if (url.includes('/contexts')) return jsonResponse(wrapEnvelope(mockContexts));
      return jsonResponse(wrapEnvelope(mockDiscovery));
    });

    renderWithProviders(
      <Routes>
        <Route path="/projects/:projectId/upgrade" element={<UpgradeAnalysisPage />} />
        <Route path="/analysis/:analysisId" element={<AnalysisOverviewPage />} />
      </Routes>,
      ['/projects/proj-1234/upgrade'],
    );

    await user.type(await screen.findByLabelText(/groupid/i), 'com.fasterxml.jackson.core');
    await user.type(screen.getByLabelText(/artifactid/i), 'jackson-databind');
    await user.type(screen.getByLabelText(/proposedversion/i), '2.18.3');
    await user.click(screen.getByRole('button', { name: /run upgrade analysis/i }));

    expect(await screen.findByText(/overall status: attention_required/i)).toBeInTheDocument();
  });

  it('displays Analysis Overview with INCOMPLETE_RESOLUTION warning when resolution fails', async () => {
    const incompleteReport = { ...mockReport, overallStatus: 'INCOMPLETE_RESOLUTION' };
    const failedAnalysis = { ...mockAnalysis, hasAnyResolutionFailures: true };
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (input) => {
      if (String(input).includes('/report')) return jsonResponse(wrapEnvelope(incompleteReport));
      return jsonResponse(wrapEnvelope(failedAnalysis));
    });

    renderWithProviders(
      <Routes>
        <Route path="/analysis/:analysisId" element={<AnalysisOverviewPage />} />
      </Routes>,
      ['/analysis/analysis-5678'],
    );

    expect(await screen.findByText(/incomplete resolution detected/i)).toBeInTheDocument();
    expect(screen.getByText('INCOMPLETE RESOLUTION')).toBeInTheDocument();
  });

  it('renders Dependency Comparison table with filtering and expandable details', async () => {
    const user = userEvent.setup();
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (input) => {
      if (String(input).includes('/report')) return jsonResponse(wrapEnvelope(mockReport));
      return jsonResponse(wrapEnvelope(mockComparisonResponse));
    });

    renderWithProviders(
      <Routes>
        <Route path="/analysis/:analysisId/comparison" element={<ComparisonPage />} />
      </Routes>,
      ['/analysis/analysis-5678/comparison'],
    );

    expect(await screen.findByRole('cell', { name: 'com.fasterxml.jackson.core:jackson-databind' })).toBeInTheDocument();
    expect(screen.getByRole('cell', { name: '2.18.2 → 2.18.3' })).toBeInTheDocument();

    await user.selectOptions(screen.getByLabelText(/filter by change category/i), 'conflict');
    expect(screen.getByText('com.fasterxml.jackson.core:jackson-core:jar')).toBeInTheDocument();
  });

  it('distinguishes ACTUAL, SIMULATED, and NOT_PERFORMED validation statuses strictly', async () => {
    const user = userEvent.setup();
    renderWithProviders(
      <div>
        <ValidationStatusBadge status="ACTUAL" />
        <ValidationStatusBadge status="SIMULATED" />
        <ValidationStatusBadge status="NOT_PERFORMED" />
      </div>,
    );
    expect(screen.getByText(/ACTUAL \(Docker\)/i)).toBeInTheDocument();
    expect(screen.getByText(/SIMULATED \(Static\)/i)).toBeInTheDocument();
    expect(screen.getByText(/NOT PERFORMED/i)).toBeInTheDocument();

    vi.spyOn(globalThis, 'fetch').mockImplementation(async (input, init) => {
      const url = String(input);
      if (url.includes('/validation/runs/active')) {
        return jsonResponse(wrapEnvelope([]));
      }
      if (url.includes('/validation/runs/latest')) {
        return jsonResponse(wrapEnvelope(null));
      }
      if (url.includes('/validation/runs') && init?.method === 'POST') {
        return jsonResponse(
          wrapEnvelope({
            runId: 'run-123',
            analysisId: 'analysis-5678',
            projectId: 'proj-1234',
            status: 'ERROR',
            goal: 'test',
            timeoutSeconds: 600,
            unlimitedTimeout: false,
            startedAt: new Date().toISOString(),
            finishedAt: new Date().toISOString(),
            totalRepresentatives: mockValidationResponse.summary.totalRepresentatives,
            completedRepresentatives: mockValidationResponse.summary.results.length,
            cancelledRepresentatives: 0,
            cancellationRequested: false,
            summary: mockValidationResponse.summary,
            message: 'Docker daemon unavailable.',
          }),
        );
      }
      if (url.includes('/validation') && init?.method === 'POST') {
        return jsonResponse(wrapEnvelope(mockValidationResponse));
      }
      return jsonResponse(wrapEnvelope(mockReport));
    });

    renderWithProviders(
      <Routes>
        <Route path="/analysis/:analysisId/validation" element={<ValidationPage />} />
      </Routes>,
      ['/analysis/analysis-5678/validation'],
    );

    await user.click(await screen.findByRole('button', { name: /run validation/i }));
    expect(await screen.findByText(/validation was not performed/i)).toBeInTheDocument();
  });

  it('supports unlimited timeout toggle and Stop Validation confirmation flow', async () => {
    const user = userEvent.setup();
    let cancelled = false;
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (input, init) => {
      const url = String(input);
      if (url.endsWith('/cancel') && init?.method === 'POST') {
        cancelled = true;
        return jsonResponse(
          wrapEnvelope({
            runId: 'run-active-1',
            analysisId: 'analysis-5678',
            projectId: 'proj-1234',
            status: 'CANCELLATION_REQUESTED',
            goal: 'test',
            timeoutSeconds: null,
            unlimitedTimeout: true,
            startedAt: new Date().toISOString(),
            finishedAt: null,
            totalRepresentatives: 2,
            completedRepresentatives: 0,
            cancelledRepresentatives: 0,
            cancellationRequested: true,
            summary: {
              totalRepresentatives: 0,
              actualCount: 0,
              simulatedCount: 0,
              notPerformedCount: 0,
              passedCount: 0,
              failedCount: 0,
              timedOutCount: 0,
              cancelledCount: 0,
              errorCount: 0,
              results: [],
            },
            message: 'Cancellation requested.',
          }),
        );
      }
      if (url.includes('/validation/runs/latest')) {
        return jsonResponse(
          wrapEnvelope({
            runId: 'run-active-1',
            analysisId: 'analysis-5678',
            projectId: 'proj-1234',
            status: cancelled ? 'CANCELLATION_REQUESTED' : 'RUNNING',
            goal: 'test',
            timeoutSeconds: null,
            unlimitedTimeout: true,
            startedAt: new Date().toISOString(),
            finishedAt: null,
            totalRepresentatives: 2,
            completedRepresentatives: 0,
            cancelledRepresentatives: 0,
            cancellationRequested: cancelled,
            summary: {
              totalRepresentatives: 0,
              actualCount: 0,
              simulatedCount: 0,
              notPerformedCount: 0,
              passedCount: 0,
              failedCount: 0,
              timedOutCount: 0,
              cancelledCount: 0,
              errorCount: 0,
              results: [],
            },
            message: cancelled ? 'Cancellation requested.' : 'Validation in progress.',
          }),
        );
      }
      return jsonResponse(wrapEnvelope(mockReport));
    });

    renderWithProviders(
      <Routes>
        <Route path="/analysis/:analysisId/validation" element={<ValidationPage />} />
      </Routes>,
      ['/analysis/analysis-5678/validation'],
    );

    const stopButtons = await screen.findAllByRole('button', { name: /stop validation/i });
    await user.click(stopButtons[0]);
    const confirmButtons = await screen.findAllByRole('button', { name: /confirm stop/i });
    await user.click(confirmButtons[0]);

    const requestedButtons = await screen.findAllByRole('button', { name: /cancellation requested/i });
    expect(requestedButtons[0]).toBeDisabled();
    expect(cancelled).toBe(true);
  });

  it('keeps validation running across page navigation and allows stopping from Dashboard', async () => {
    const user = userEvent.setup();
    let cancelled = false;
    const makeRun = () => ({
      runId: 'run-nav-1',
      analysisId: 'analysis-5678',
      projectId: 'proj-1234',
      repositoryUrl: 'https://github.com/example/demo',
      status: cancelled ? 'CANCELLATION_REQUESTED' : 'RUNNING',
      goal: 'test',
      currentContextId: 'ctx-jdk21-linux',
      timeoutSeconds: 600,
      unlimitedTimeout: false,
      startedAt: new Date().toISOString(),
      finishedAt: null,
      totalRepresentatives: 2,
      completedRepresentatives: 1,
      cancelledRepresentatives: 0,
      cancellationRequested: cancelled,
      summary: {
        totalRepresentatives: 1,
        actualCount: 1,
        simulatedCount: 0,
        notPerformedCount: 0,
        passedCount: 1,
        failedCount: 0,
        timedOutCount: 0,
        cancelledCount: 0,
        errorCount: 0,
        results: [],
      },
      message: cancelled ? 'Cancellation requested.' : 'Validation in progress.',
    });

    vi.spyOn(globalThis, 'fetch').mockImplementation(async (input, init) => {
      const url = String(input);
      if (url.endsWith('/cancel') && init?.method === 'POST') {
        cancelled = true;
        return jsonResponse(wrapEnvelope(makeRun()));
      }
      if (url.includes('/validation/runs/active')) {
        return jsonResponse(wrapEnvelope([makeRun()]));
      }
      if (url.includes('/validation/runs/latest') || url.includes('/validation/runs/run-nav-1')) {
        return jsonResponse(wrapEnvelope(makeRun()));
      }
      return jsonResponse(wrapEnvelope(mockReport));
    });

    renderWithProviders(
      <Routes>
        <Route path="/" element={<DashboardPage />} />
        <Route path="/analysis/:analysisId/validation" element={<ValidationPage />} />
      </Routes>,
      ['/analysis/analysis-5678/validation'],
    );

    const banner = await screen.findByRole('region', { name: /active upgrade validations/i });
    expect(within(banner).getByText(/1\/2/i)).toBeInTheDocument();

    // Navigate to Dashboard while validation is running
    await user.click(screen.getAllByRole('link', { name: /^dashboard$/i })[0]);
    expect(await screen.findByRole('heading', { name: /dashboard/i })).toBeInTheDocument();

    // Persistent banner remains visible and validation was NOT cancelled
    const dashboardBanner = await screen.findByRole('region', { name: /active upgrade validations/i });
    expect(within(dashboardBanner).getByText(/1\/2/i)).toBeInTheDocument();
    expect(cancelled).toBe(false);

    // Stop validation directly from the Dashboard banner
    await user.click(within(dashboardBanner).getByRole('button', { name: /stop validation/i }));
    await user.click(within(dashboardBanner).getByRole('button', { name: /confirm stop/i }));

    expect(
      await within(dashboardBanner).findByRole('button', { name: /cancellation requested/i }),
    ).toBeDisabled();
    expect(cancelled).toBe(true);
  });

  it('loads Final Report and triggers backend PDF download', async () => {
    const user = userEvent.setup();
    const clickSpy = vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(() => {});
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (input) => {
      if (String(input).includes('/report/pdf')) {
        return new Response(new Uint8Array([0x25, 0x50, 0x44, 0x46]), {
          status: 200,
          headers: {
            'Content-Type': 'application/pdf',
            'Content-Disposition': 'attachment; filename="UpgradeGuard_Analysis_analysis-5678.pdf"',
          },
        });
      }
      return jsonResponse(wrapEnvelope(mockReport));
    });

    renderWithProviders(
      <Routes>
        <Route path="/analysis/:analysisId/report" element={<ReportPage />} />
      </Routes>,
      ['/analysis/analysis-5678/report'],
    );

    const downloadBtn = await screen.findByRole('button', { name: /download pdf report/i });
    await waitFor(() => expect(downloadBtn).toBeEnabled());
    await user.click(downloadBtn);

    expect(await screen.findByText(/UpgradeGuard_Analysis_analysis-5678\.pdf/i)).toBeInTheDocument();
    expect(clickSpy).toHaveBeenCalled();
  });

  it('shows friendly error summary with expandable technical details', async () => {
    const user = userEvent.setup();
    const err = new ApiError({
      message: 'Non-resolvable parent POM for com.example:demo:1.0.0',
      status: 502,
    });

    renderWithProviders(<ErrorState title="Analysis failed" error={err} />);

    expect(
      screen.getByText(/Could not resolve the Maven parent POM/i),
    ).toBeInTheDocument();
    expect(
      screen.queryByText(/Non-resolvable parent POM for com\.example:demo:1\.0\.0/i),
    ).not.toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: /technical details/i }));
    expect(
      screen.getByText(/Non-resolvable parent POM for com\.example:demo:1\.0\.0/i),
    ).toBeInTheDocument();
  });

  it('renders InfoTip and ExpandableSection with keyboard and click accessibility', async () => {
    const user = userEvent.setup();
    renderWithProviders(
      <div>
        <InfoTip label="Impact Signature" content="Identifies dependency changes in a context." />
        <ExpandableSection title="Limitations" summary="Representative scope">
          <p>Only representative contexts are tested.</p>
        </ExpandableSection>
      </div>,
    );

    const tipBtn = screen.getByRole('button', { name: /about impact signature/i });
    await user.click(tipBtn);
    expect(screen.getByRole('tooltip')).toHaveTextContent(/Identifies dependency changes/i);

    await user.keyboard('{Escape}');
    expect(screen.queryByRole('tooltip')).not.toBeInTheDocument();

    const expandBtn = screen.getByRole('button', { name: /limitations/i });
    expect(screen.queryByText(/Only representative contexts are tested/i)).not.toBeInTheDocument();
    await user.click(expandBtn);
    expect(screen.getByText(/Only representative contexts are tested/i)).toBeInTheDocument();
  });
});
