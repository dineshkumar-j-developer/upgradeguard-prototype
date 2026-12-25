import { useEffect, useState } from 'react';
import { Link, useParams } from 'react-router-dom';
import { Download, FileBarChart2, RefreshCw } from 'lucide-react';
import { AppShell } from '../components/layout/AppShell';
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '../components/ui/Card';
import { Button } from '../components/ui/Button';
import { Badge } from '../components/ui/Badge';
import { Alert } from '../components/ui/Alert';
import { EmptyState, ErrorState, PageSkeleton, ProcessingNotice } from '../components/ui/Feedback';
import { DiagnosticsList } from '../components/ui/DiagnosticsList';
import { InfoTip } from '../components/ui/Tooltip';
import {
  BuildOutcomeBadge,
  OverallStatusBadge,
  overallStatusDescription,
  ResolutionStatusBadge,
  ValidationStatusBadge,
} from '../components/status/StatusBadge';
import { useAnalysisReport } from '../api/queries';
import { upgradeGuardApi } from '../api/endpoints';
import { useSession } from '../context/SessionContext';
import { formatDateTime, formatDuration, formatPercent, shortHash } from '../utils/format';

export function ReportPage() {
  const { analysisId: routeAnalysisId } = useParams<{ analysisId: string }>();
  const { activeAnalysisId, setActiveAnalysisId } = useSession();
  const analysisId = routeAnalysisId ?? activeAnalysisId ?? undefined;

  useEffect(() => {
    if (routeAnalysisId && routeAnalysisId !== activeAnalysisId) {
      setActiveAnalysisId(routeAnalysisId);
    }
  }, [routeAnalysisId, activeAnalysisId, setActiveAnalysisId]);

  const reportQuery = useAnalysisReport(analysisId);
  const [downloadingPdf, setDownloadingPdf] = useState(false);
  const [pdfError, setPdfError] = useState<unknown>(null);
  const [downloadedFile, setDownloadedFile] = useState<string | null>(null);

  if (!analysisId) {
    return (
      <AppShell
        title="Final Report"
        description="Consolidated UpgradeGuard report and backend-generated A4 PDF download."
        breadcrumbs={[{ label: 'Dashboard', to: '/' }, { label: 'Reports' }]}
      >
        <EmptyState
          icon={<FileBarChart2 className="h-6 w-6" />}
          title="No analysis selected"
          description="Complete an upgrade analysis to view the consolidated final report and download its PDF."
          action={
            <Link to="/connect">
              <Button>Connect Repository</Button>
            </Link>
          }
        />
      </AppShell>
    );
  }

  const handleDownloadPdf = async () => {
    setPdfError(null);
    setDownloadedFile(null);
    setDownloadingPdf(true);
    try {
      const filename = await upgradeGuardApi.downloadReportPdf(analysisId);
      setDownloadedFile(filename);
    } catch (err) {
      setPdfError(err);
    } finally {
      setDownloadingPdf(false);
    }
  };

  const report = reportQuery.data;

  return (
    <AppShell
      title="Final Report"
      description={`Consolidated report for analysis ${analysisId}`}
      breadcrumbs={[
        { label: 'Dashboard', to: '/' },
        { label: 'Analysis', to: `/analysis/${encodeURIComponent(analysisId)}` },
        { label: 'Final Report' },
      ]}
      actions={
        <>
          <Button
            variant="outline"
            size="sm"
            onClick={() => reportQuery.refetch()}
            loading={reportQuery.isFetching}
            icon={<RefreshCw className="h-3.5 w-3.5" />}
          >
            Refresh
          </Button>
          <Button
            size="sm"
            onClick={handleDownloadPdf}
            loading={downloadingPdf}
            disabled={!report}
            icon={<Download className="h-3.5 w-3.5" />}
          >
            {downloadingPdf ? 'Downloading PDF…' : 'Download PDF Report'}
          </Button>
        </>
      }
    >
      {reportQuery.isLoading && <PageSkeleton />}
      {reportQuery.isError && (
        <ErrorState
          title="Failed to load consolidated report"
          error={reportQuery.error}
          onRetry={() => reportQuery.refetch()}
        />
      )}

      {downloadingPdf && (
        <div className="mb-5">
          <ProcessingNotice
            title="Generating PDF report…"
            detail="Building the consolidated A4 PDF report on the backend."
          />
        </div>
      )}

      {pdfError !== null && (
        <div className="mb-6">
          <ErrorState title="PDF report download failed" error={pdfError} onRetry={handleDownloadPdf} />
        </div>
      )}

      {downloadedFile && (
        <div className="mb-6">
          <Alert variant="success" title="PDF Downloaded">
            Downloaded backend-generated report <code className="font-mono text-xs">{downloadedFile}</code>.
          </Alert>
        </div>
      )}

      {report && (
        <div className="space-y-6">
          <Alert
            variant={
              report.overallStatus === 'READY_FOR_REVIEW'
                ? 'success'
                : report.overallStatus === 'ATTENTION_REQUIRED'
                  ? 'warning'
                  : 'danger'
            }
            title={`Overall Status: ${report.overallStatus}`}
          >
            {overallStatusDescription(report.overallStatus)}
          </Alert>

          <Card>
            <CardHeader>
              <div className="flex flex-wrap items-center justify-between gap-2">
                <div>
                  <CardTitle>{report.project.name || report.project.repository || 'Project Summary'}</CardTitle>
                  <CardDescription>
                    Generated {formatDateTime(report.generatedAt)}
                  </CardDescription>
                </div>
                <OverallStatusBadge status={report.overallStatus} />
              </div>
            </CardHeader>
            <CardContent>
              <dl className="grid grid-cols-1 gap-4 text-sm sm:grid-cols-2 lg:grid-cols-4">
                <div>
                  <dt className="text-xs text-slate-500">Repository URL</dt>
                  <dd className="mt-0.5 break-all font-mono text-xs">{report.project.repositoryUrl}</dd>
                </div>
                <div>
                  <dt className="text-xs text-slate-500">Branch / Commit</dt>
                  <dd className="mt-0.5 font-mono text-xs">
                    {report.project.defaultBranch ?? '—'} @ {report.project.commitSha ? shortHash(report.project.commitSha, 12) : '—'}
                  </dd>
                </div>
                <div>
                  <dt className="text-xs text-slate-500">Target Upgrade</dt>
                  <dd className="mt-0.5 font-mono text-xs font-semibold">
                    {report.proposal.groupId}:{report.proposal.artifactId} ({report.proposal.currentVersion ?? '?'} → {report.proposal.proposedVersion})
                  </dd>
                </div>
                <div>
                  <dt className="flex items-center gap-1 text-xs text-slate-500">
                    <span>Context Reduction</span>
                    <InfoTip
                      label="Context Reduction"
                      content="Equivalent build contexts are grouped so only one representative per group requires validation."
                    />
                  </dt>
                  <dd className="mt-0.5 text-sm font-semibold tabular-nums">
                    {report.reduction.originalContextCount} → {report.reduction.representativeContextCount} ({formatPercent(report.reduction.reductionPercentage)})
                  </dd>
                </div>
              </dl>
            </CardContent>
          </Card>

          <div className="grid grid-cols-1 gap-6 lg:grid-cols-2">
            <Card>
              <CardHeader>
                <CardTitle>Dependency Graphs Summary</CardTitle>
              </CardHeader>
              <CardContent className="grid grid-cols-2 gap-4 text-sm">
                <div className="rounded-lg bg-slate-50 p-3 dark:bg-slate-800/60">
                  <p className="text-xs text-slate-500">Before Graphs</p>
                  <p className="mt-1 text-xl font-bold tabular-nums">{report.dependencyGraphs.beforeGraphs.length}</p>
                </div>
                <div className="rounded-lg bg-slate-50 p-3 dark:bg-slate-800/60">
                  <p className="text-xs text-slate-500">After Graphs</p>
                  <p className="mt-1 text-xl font-bold tabular-nums">{report.dependencyGraphs.afterGraphs.length}</p>
                </div>
              </CardContent>
            </Card>

            <Card>
              <CardHeader>
                <CardTitle>Validation Summary</CardTitle>
              </CardHeader>
              <CardContent className="grid grid-cols-3 gap-3 text-sm">
                <div className="rounded-lg bg-emerald-50 p-3 dark:bg-emerald-950/40">
                  <p className="text-xs text-emerald-700 dark:text-emerald-300">ACTUAL</p>
                  <p className="mt-1 text-xl font-bold tabular-nums">{report.validationSummary.actualCount}</p>
                </div>
                <div className="rounded-lg bg-amber-50 p-3 dark:bg-amber-950/40">
                  <p className="text-xs text-amber-800 dark:text-amber-300">SIMULATED</p>
                  <p className="mt-1 text-xl font-bold tabular-nums">{report.validationSummary.simulatedCount}</p>
                </div>
                <div className="rounded-lg bg-slate-100 p-3 dark:bg-slate-800">
                  <p className="text-xs text-slate-600 dark:text-slate-300">NOT PERFORMED</p>
                  <p className="mt-1 text-xl font-bold tabular-nums">{report.validationSummary.notPerformedCount}</p>
                </div>
              </CardContent>
            </Card>
          </div>

          <Card>
            <CardHeader>
              <CardTitle>Upgrade Origins ({report.upgradeOrigins.length})</CardTitle>
            </CardHeader>
            <CardContent>
              {report.upgradeOrigins.length === 0 ? (
                <p className="text-sm text-slate-500">No upgrade origins recorded.</p>
              ) : (
                <div className="overflow-x-auto rounded-lg border border-slate-200 dark:border-slate-800">
                  <table className="min-w-full divide-y divide-slate-200 text-sm dark:divide-slate-800">
                    <thead className="bg-slate-50 text-left text-xs font-semibold uppercase tracking-wide text-slate-500 dark:bg-slate-900 dark:text-slate-400">
                      <tr>
                        <th className="px-3 py-2">Source File</th>
                        <th className="px-3 py-2">Origin</th>
                        <th className="px-3 py-2">Previous → New</th>
                        <th className="px-3 py-2">Applied</th>
                        <th className="px-3 py-2">Note</th>
                      </tr>
                    </thead>
                    <tbody className="divide-y divide-slate-100 dark:divide-slate-800">
                      {report.upgradeOrigins.map((o, idx) => (
                        <tr key={idx}>
                          <td className="px-3 py-2 font-mono text-xs">{o.sourceFile}</td>
                          <td className="px-3 py-2"><Badge variant="info">{o.originType}</Badge></td>
                          <td className="px-3 py-2 font-mono text-xs">
                            {o.previousValue ?? '—'} → {o.newValue ?? '—'}
                          </td>
                          <td className="px-3 py-2">
                            <Badge variant={o.applied ? 'success' : 'warning'}>{o.applied ? 'Yes' : 'No'}</Badge>
                          </td>
                          <td className="px-3 py-2 text-xs text-slate-600 dark:text-slate-400">{o.note ?? '—'}</td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                </div>
              )}
            </CardContent>
          </Card>

          <Card>
            <CardHeader>
              <CardTitle>Comparison Summary ({report.comparisons.length})</CardTitle>
            </CardHeader>
            <CardContent>
              <div className="overflow-x-auto rounded-lg border border-slate-200 dark:border-slate-800">
                <table className="min-w-full divide-y divide-slate-200 text-sm dark:divide-slate-800">
                  <thead className="bg-slate-50 text-left text-xs font-semibold uppercase tracking-wide text-slate-500 dark:bg-slate-900 dark:text-slate-400">
                    <tr>
                      <th className="px-3 py-2">Context</th>
                      <th className="px-3 py-2">Before / After</th>
                      <th className="px-3 py-2">Added</th>
                      <th className="px-3 py-2">Removed</th>
                      <th className="px-3 py-2">Upgraded</th>
                      <th className="px-3 py-2">Downgraded</th>
                      <th className="px-3 py-2">Conflicts</th>
                    </tr>
                  </thead>
                  <tbody className="divide-y divide-slate-100 dark:divide-slate-800">
                    {report.comparisons.map((cmp) => (
                      <tr key={cmp.contextId}>
                        <td className="px-3 py-2 font-mono text-xs font-semibold">{cmp.contextId}</td>
                        <td className="px-3 py-2 whitespace-nowrap">
                          <div className="flex items-center gap-1">
                            <ResolutionStatusBadge status={cmp.beforeStatus} />
                            <span className="text-xs text-slate-400">→</span>
                            <ResolutionStatusBadge status={cmp.afterStatus} />
                          </div>
                        </td>
                        <td className="px-3 py-2 text-xs tabular-nums">{cmp.addedDependencies.length}</td>
                        <td className="px-3 py-2 text-xs tabular-nums">{cmp.removedDependencies.length}</td>
                        <td className="px-3 py-2 text-xs tabular-nums">{cmp.upgradedDependencies.length}</td>
                        <td className="px-3 py-2 text-xs tabular-nums">{cmp.downgradedDependencies.length}</td>
                        <td className="px-3 py-2 text-xs tabular-nums">{cmp.potentialConflicts.length}</td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            </CardContent>
          </Card>

          {report.validationSummary.results.length > 0 && (
            <Card>
              <CardHeader>
                <CardTitle>Representative Validation Details</CardTitle>
              </CardHeader>
              <CardContent>
                <div className="overflow-x-auto rounded-lg border border-slate-200 dark:border-slate-800">
                  <table className="min-w-full divide-y divide-slate-200 text-sm dark:divide-slate-800">
                    <thead className="bg-slate-50 text-left text-xs font-semibold uppercase tracking-wide text-slate-500 dark:bg-slate-900 dark:text-slate-400">
                      <tr>
                        <th className="px-3 py-2">Context</th>
                        <th className="px-3 py-2">Execution Status</th>
                        <th className="px-3 py-2">Outcome</th>
                        <th className="px-3 py-2">Goal</th>
                        <th className="px-3 py-2">Duration</th>
                        <th className="px-3 py-2">Reason</th>
                      </tr>
                    </thead>
                    <tbody className="divide-y divide-slate-100 dark:divide-slate-800">
                      {report.validationSummary.results.map((r) => (
                        <tr key={`${r.groupId}-${r.contextId}`}>
                          <td className="px-3 py-2 font-mono text-xs font-semibold">{r.contextId}</td>
                          <td className="px-3 py-2"><ValidationStatusBadge status={r.validationStatus} /></td>
                          <td className="px-3 py-2"><BuildOutcomeBadge outcome={r.buildOutcome} /></td>
                          <td className="px-3 py-2 font-mono text-xs">{r.goal}</td>
                          <td className="px-3 py-2 text-xs tabular-nums">{formatDuration(r.durationMs)}</td>
                          <td className="px-3 py-2 text-xs text-slate-600 dark:text-slate-400">{r.reason ?? '—'}</td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                </div>
              </CardContent>
            </Card>
          )}

          <div className="grid grid-cols-1 gap-6 lg:grid-cols-2">
            <Card>
              <CardHeader><CardTitle>Recommendations</CardTitle></CardHeader>
              <CardContent>
                {report.recommendations.length === 0 ? (
                  <p className="text-sm text-slate-500">No recommendations reported.</p>
                ) : (
                  <ul className="list-inside list-disc space-y-1.5 text-sm text-slate-700 dark:text-slate-300">
                    {report.recommendations.map((rec, i) => <li key={i}>{rec}</li>)}
                  </ul>
                )}
              </CardContent>
            </Card>
            <Card>
              <CardHeader><CardTitle>Known Limitations</CardTitle></CardHeader>
              <CardContent>
                {report.knownLimitations.length === 0 ? (
                  <p className="text-sm text-slate-500">No limitations reported.</p>
                ) : (
                  <ul className="list-inside list-disc space-y-1.5 text-sm text-slate-700 dark:text-slate-300">
                    {report.knownLimitations.map((lim, i) => <li key={i}>{lim}</li>)}
                  </ul>
                )}
              </CardContent>
            </Card>
          </div>

          <Card>
            <CardHeader><CardTitle>Diagnostics ({report.diagnostics.length})</CardTitle></CardHeader>
            <CardContent>
              <DiagnosticsList diagnostics={report.diagnostics} />
            </CardContent>
          </Card>
        </div>
      )}
    </AppShell>
  );
}
