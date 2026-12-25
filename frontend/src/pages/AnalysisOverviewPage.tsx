import { useEffect } from 'react';
import { Link, useParams } from 'react-router-dom';
import {
  FileBarChart2,
  Fingerprint,
  GitCompare,
  RefreshCw,
  ShieldCheck,
} from 'lucide-react';
import { AppShell } from '../components/layout/AppShell';
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '../components/ui/Card';
import { Button } from '../components/ui/Button';
import { Badge } from '../components/ui/Badge';
import { Alert } from '../components/ui/Alert';
import { EmptyState, ErrorState, PageSkeleton } from '../components/ui/Feedback';
import { DiagnosticsList } from '../components/ui/DiagnosticsList';
import { InfoTip } from '../components/ui/Tooltip';
import {
  OverallStatusBadge,
  overallStatusDescription,
  ResolutionStatusBadge,
} from '../components/status/StatusBadge';
import { useAnalysis, useAnalysisReport } from '../api/queries';
import { useSession } from '../context/SessionContext';
import { formatDateTime, formatPercent } from '../utils/format';

export function AnalysisOverviewPage() {
  const { analysisId: routeAnalysisId } = useParams<{ analysisId: string }>();
  const { activeAnalysisId, setActiveAnalysisId } = useSession();
  const analysisId = routeAnalysisId ?? activeAnalysisId ?? undefined;

  useEffect(() => {
    if (routeAnalysisId && routeAnalysisId !== activeAnalysisId) {
      setActiveAnalysisId(routeAnalysisId);
    }
  }, [routeAnalysisId, activeAnalysisId, setActiveAnalysisId]);

  const analysisQuery = useAnalysis(analysisId);
  const reportQuery = useAnalysisReport(analysisId);

  if (!analysisId) {
    return (
      <AppShell
        title="Analysis Overview"
        description="Inspect the consolidated status, impact summary, origins, diagnostics, and recommendations for an upgrade analysis."
        breadcrumbs={[{ label: 'Dashboard', to: '/' }, { label: 'Analysis Overview' }]}
      >
        <EmptyState
          icon={<GitCompare className="h-6 w-6" />}
          title="No analysis selected"
          description="Run an upgrade proposal first to inspect analysis results."
          action={
            <Link to="/connect">
              <Button>Connect Repository</Button>
            </Link>
          }
        />
      </AppShell>
    );
  }

  const analysis = analysisQuery.data;
  const report = reportQuery.data;
  const overallStatus = report?.overallStatus;
  const statusAlertVariant =
    overallStatus === 'READY_FOR_REVIEW'
      ? 'success'
      : overallStatus === 'ATTENTION_REQUIRED'
        ? 'warning'
        : 'danger';

  const base = `/analysis/${encodeURIComponent(analysisId)}`;

  return (
    <AppShell
      title="Analysis Overview"
      description={`Analysis ID: ${analysisId}`}
      breadcrumbs={[{ label: 'Dashboard', to: '/' }, { label: 'Analysis Overview' }]}
      actions={
        <>
          <Button
            variant="outline"
            size="sm"
            onClick={() => {
              analysisQuery.refetch();
              reportQuery.refetch();
            }}
            loading={analysisQuery.isFetching || reportQuery.isFetching}
            icon={<RefreshCw className="h-3.5 w-3.5" />}
          >
            Reload Analysis
          </Button>
          <Link to={`${base}/validation`}>
            <Button variant="outline" size="sm" icon={<ShieldCheck className="h-3.5 w-3.5" />}>
              Validation
            </Button>
          </Link>
          <Link to={`${base}/report`}>
            <Button size="sm" icon={<FileBarChart2 className="h-3.5 w-3.5" />}>
              Final Report
            </Button>
          </Link>
        </>
      }
    >
      {(analysisQuery.isLoading || reportQuery.isLoading) && !analysis && <PageSkeleton />}

      {analysisQuery.isError && (
        <ErrorState
          title="Could not load upgrade analysis"
          error={analysisQuery.error}
          onRetry={() => analysisQuery.refetch()}
        />
      )}

      {analysis && (
        <div className="space-y-6">
          {report && (
            <Alert
              variant={statusAlertVariant}
              title={`Overall Status: ${report.overallStatus}`}
            >
              {overallStatusDescription(report.overallStatus)}
            </Alert>
          )}

          {analysis.hasAnyResolutionFailures && (
            <Alert variant="danger" title="Incomplete Resolution Detected">
              One or more build contexts failed or resolved only partially. Do not treat this
              analysis as complete or successful.
            </Alert>
          )}

          <div className="grid grid-cols-1 gap-4 sm:grid-cols-2 lg:grid-cols-5">
            <MetricCard
              label="Overall Status"
              value={report ? <OverallStatusBadge status={report.overallStatus} /> : <Badge variant="neutral">Loading…</Badge>}
            />
            <MetricCard label="Build Contexts" value={String(analysis.contextCount)} />
            <MetricCard
              label="Distinct Signatures"
              value={String(analysis.distinctSignatureCount)}
              tip="Unique dependency impact patterns observed across your build contexts."
            />
            <MetricCard
              label="Contexts Reduced"
              value={`${analysis.reductionCount} (${formatPercent(analysis.reductionPercentage)})`}
              tip="Redundant contexts grouped under a single representative for validation."
            />
            <MetricCard
              label="Potential Conflicts"
              tip="Dependencies where Maven mediated between multiple requested versions."
              value={
                analysis.hasAnyPotentialConflicts ? (
                  <Badge variant="warning">Detected</Badge>
                ) : (
                  <Badge variant="neutral">None reported</Badge>
                )
              }
            />
          </div>

          <div className="grid grid-cols-1 gap-6 lg:grid-cols-2">
            <Card>
              <CardHeader>
                <CardTitle>Upgrade Proposal</CardTitle>
                <CardDescription>Analyzed {formatDateTime(analysis.analyzedAt)}</CardDescription>
              </CardHeader>
              <CardContent>
                <dl className="grid grid-cols-2 gap-3 text-sm">
                  <Field label="groupId" value={analysis.proposal.groupId} mono />
                  <Field label="artifactId" value={analysis.proposal.artifactId} mono />
                  <Field label="currentVersion" value={analysis.proposal.currentVersion ?? '—'} mono />
                  <Field label="proposedVersion" value={analysis.proposal.proposedVersion} mono />
                  <Field label="type" value={analysis.proposal.type} mono />
                  <Field label="classifier" value={analysis.proposal.classifier || '—'} mono />
                </dl>
              </CardContent>
            </Card>

            <Card>
              <CardHeader>
                <CardTitle>Project Summary</CardTitle>
                <CardDescription>{report?.project.repositoryUrl ?? analysis.repositoryUrl}</CardDescription>
              </CardHeader>
              <CardContent>
                {report ? (
                  <dl className="grid grid-cols-2 gap-3 text-sm">
                    <Field label="Name" value={report.project.name ?? '—'} />
                    <Field label="Owner / Repo" value={`${report.project.owner ?? ''}/${report.project.repository ?? ''}`} mono />
                    <Field label="Default Branch" value={report.project.defaultBranch ?? '—'} mono />
                    <Field label="Commit SHA" value={report.project.commitSha ?? '—'} mono />
                  </dl>
                ) : (
                  <p className="text-sm text-slate-500">Report metadata unavailable.</p>
                )}
              </CardContent>
            </Card>
          </div>

          <div className="grid grid-cols-1 gap-4 sm:grid-cols-2 lg:grid-cols-4">
            <QuickNavCard
              to={`${base}/comparison`}
              icon={<GitCompare className="h-4 w-4" />}
              title="Dependency Comparison"
              subtitle={`${analysis.comparisons.length} context comparison(s)`}
            />
            <QuickNavCard
              to={`${base}/signatures`}
              icon={<Fingerprint className="h-4 w-4" />}
              title="Impact Signatures & Groups"
              subtitle={`${analysis.reduction.representativeContextCount} representative(s)`}
            />
            <QuickNavCard
              to={`${base}/validation`}
              icon={<ShieldCheck className="h-4 w-4" />}
              title="Validation"
              subtitle={
                report
                  ? `${report.validationSummary.actualCount} actual / ${report.validationSummary.simulatedCount} simulated / ${report.validationSummary.notPerformedCount} not performed`
                  : 'Run representative validation'
              }
            />
            <QuickNavCard
              to={`${base}/report`}
              icon={<FileBarChart2 className="h-4 w-4" />}
              title="Final Report & PDF"
              subtitle="Consolidated report & PDF download"
            />
          </div>

          {report && report.upgradeOrigins.length > 0 && (
            <Card>
              <CardHeader>
                <CardTitle>Upgrade Origins</CardTitle>
                <CardDescription>
                  Exact POM locations and modifications applied during isolated upgrade simulation.
                </CardDescription>
              </CardHeader>
              <CardContent>
                <div className="overflow-x-auto rounded-lg border border-slate-200 dark:border-slate-800">
                  <table className="min-w-full divide-y divide-slate-200 text-sm dark:divide-slate-800">
                    <thead className="bg-slate-50 text-left text-xs font-semibold uppercase tracking-wide text-slate-500 dark:bg-slate-900 dark:text-slate-400">
                      <tr>
                        <th className="px-3 py-2">Source File</th>
                        <th className="px-3 py-2">Origin Type</th>
                        <th className="px-3 py-2">Change</th>
                        <th className="px-3 py-2">Applied</th>
                        <th className="px-3 py-2">Note</th>
                      </tr>
                    </thead>
                    <tbody className="divide-y divide-slate-100 dark:divide-slate-800">
                      {report.upgradeOrigins.map((origin, idx) => (
                        <tr key={`${origin.sourceFile}-${idx}`}>
                          <td className="px-3 py-2 font-mono text-xs">{origin.sourceFile}</td>
                          <td className="px-3 py-2"><Badge variant="info">{origin.originType}</Badge></td>
                          <td className="px-3 py-2 font-mono text-xs">
                            {origin.propertyName ? `${origin.propertyName}: ` : ''}
                            {origin.previousValue ?? '—'} → {origin.newValue ?? '—'}
                          </td>
                          <td className="px-3 py-2">
                            <Badge variant={origin.applied ? 'success' : 'warning'}>
                              {origin.applied ? 'Yes' : 'No'}
                            </Badge>
                          </td>
                          <td className="px-3 py-2 text-xs text-slate-600 dark:text-slate-400">{origin.note ?? '—'}</td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                </div>
              </CardContent>
            </Card>
          )}

          <Card>
            <CardHeader>
              <CardTitle>Context Comparison Summary</CardTitle>
              <CardDescription>Per-context resolution status and change flags.</CardDescription>
            </CardHeader>
            <CardContent>
              <div className="overflow-x-auto rounded-lg border border-slate-200 dark:border-slate-800">
                <table className="min-w-full divide-y divide-slate-200 text-sm dark:divide-slate-800">
                  <thead className="bg-slate-50 text-left text-xs font-semibold uppercase tracking-wide text-slate-500 dark:bg-slate-900 dark:text-slate-400">
                    <tr>
                      <th className="px-3 py-2">Context</th>
                      <th className="px-3 py-2">Before</th>
                      <th className="px-3 py-2">After</th>
                      <th className="px-3 py-2">+Added</th>
                      <th className="px-3 py-2">-Removed</th>
                      <th className="px-3 py-2">↑Upgraded</th>
                      <th className="px-3 py-2">↓Downgraded</th>
                      <th className="px-3 py-2">Conflicts</th>
                    </tr>
                  </thead>
                  <tbody className="divide-y divide-slate-100 dark:divide-slate-800">
                    {analysis.comparisons.map((cmp) => (
                      <tr key={cmp.contextId}>
                        <td className="px-3 py-2 font-mono text-xs font-semibold">{cmp.contextId}</td>
                        <td className="px-3 py-2"><ResolutionStatusBadge status={cmp.beforeStatus} /></td>
                        <td className="px-3 py-2"><ResolutionStatusBadge status={cmp.afterStatus} /></td>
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

          {report && (
            <div className="grid grid-cols-1 gap-6 lg:grid-cols-2">
              <Card>
                <CardHeader>
                  <CardTitle>Recommendations</CardTitle>
                </CardHeader>
                <CardContent>
                  {report.recommendations.length === 0 ? (
                    <p className="text-sm text-slate-500">No recommendations reported.</p>
                  ) : (
                    <ul className="list-inside list-disc space-y-1.5 text-sm text-slate-700 dark:text-slate-300">
                      {report.recommendations.map((rec, idx) => (
                        <li key={idx}>{rec}</li>
                      ))}
                    </ul>
                  )}
                </CardContent>
              </Card>

              <Card>
                <CardHeader>
                  <CardTitle>Known Limitations</CardTitle>
                </CardHeader>
                <CardContent>
                  {report.knownLimitations.length === 0 ? (
                    <p className="text-sm text-slate-500">No limitations reported.</p>
                  ) : (
                    <ul className="list-inside list-disc space-y-1.5 text-sm text-slate-700 dark:text-slate-300">
                      {report.knownLimitations.map((lim, idx) => (
                        <li key={idx}>{lim}</li>
                      ))}
                    </ul>
                  )}
                </CardContent>
              </Card>
            </div>
          )}

          {report && (
            <Card>
              <CardHeader>
                <CardTitle>Diagnostics</CardTitle>
              </CardHeader>
              <CardContent>
                <DiagnosticsList diagnostics={report.diagnostics} />
              </CardContent>
            </Card>
          )}
        </div>
      )}
    </AppShell>
  );
}

function MetricCard({ label, value, tip }: { label: string; value: React.ReactNode; tip?: string }) {
  return (
    <Card>
      <CardContent className="py-4">
        <p className="flex items-center gap-1 text-xs font-medium text-slate-500 dark:text-slate-400">
          <span>{label}</span>
          {tip && <InfoTip label={label} content={tip} />}
        </p>
        <div className="mt-1.5 text-lg font-bold text-slate-900 dark:text-slate-100">{value}</div>
      </CardContent>
    </Card>
  );
}

function Field({ label, value, mono = false }: { label: string; value: string; mono?: boolean }) {
  return (
    <div>
      <dt className="text-xs text-slate-500 dark:text-slate-400">{label}</dt>
      <dd className={`mt-0.5 break-all font-medium text-slate-900 dark:text-slate-100 ${mono ? 'font-mono text-xs' : 'text-sm'}`}>
        {value}
      </dd>
    </div>
  );
}

function QuickNavCard({
  to,
  icon,
  title,
  subtitle,
}: {
  to: string;
  icon: React.ReactNode;
  title: string;
  subtitle: string;
}) {
  return (
    <Link
      to={to}
      className="flex items-start gap-3 rounded-xl border border-slate-200 bg-white p-4 transition-colors hover:border-indigo-300 hover:bg-indigo-50/40 dark:border-slate-800 dark:bg-slate-900 dark:hover:border-indigo-700 dark:hover:bg-indigo-950/20"
    >
      <span className="flex h-9 w-9 shrink-0 items-center justify-center rounded-lg bg-indigo-50 text-indigo-600 dark:bg-indigo-950 dark:text-indigo-400">
        {icon}
      </span>
      <div className="min-w-0">
        <p className="text-sm font-semibold text-slate-900 dark:text-slate-100">{title}</p>
        <p className="mt-0.5 text-xs text-slate-500 dark:text-slate-400">{subtitle}</p>
      </div>
    </Link>
  );
}
