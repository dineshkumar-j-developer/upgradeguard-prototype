import { useEffect, useState } from 'react';
import { Link, useParams } from 'react-router-dom';
import { useForm, type Resolver } from 'react-hook-form';
import { zodResolver } from '@hookform/resolvers/zod';
import { Play, ShieldCheck, ChevronDown, ChevronRight } from 'lucide-react';
import { AppShell } from '../components/layout/AppShell';
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '../components/ui/Card';
import { Button } from '../components/ui/Button';
import { Input, Select } from '../components/ui/Field';
import { Alert } from '../components/ui/Alert';
import { EmptyState, ErrorState, ProcessingNotice } from '../components/ui/Feedback';
import { ExpandableSection } from '../components/ui/ExpandableSection';
import { BuildOutcomeBadge, ValidationStatusBadge } from '../components/status/StatusBadge';
import { useAnalysisReport, useRunValidation } from '../api/queries';
import { useSession } from '../context/SessionContext';
import { validationSchema, type ValidationFormValues } from '../utils/validation';
import { formatDuration } from '../utils/format';
import type { ValidationSummaryDto } from '../types/api';

export function ValidationPage() {
  const { analysisId: routeAnalysisId } = useParams<{ analysisId: string }>();
  const { activeAnalysisId, setActiveAnalysisId } = useSession();
  const analysisId = routeAnalysisId ?? activeAnalysisId ?? undefined;

  useEffect(() => {
    if (routeAnalysisId && routeAnalysisId !== activeAnalysisId) {
      setActiveAnalysisId(routeAnalysisId);
    }
  }, [routeAnalysisId, activeAnalysisId, setActiveAnalysisId]);

  const reportQuery = useAnalysisReport(analysisId);
  const runMutation = useRunValidation(analysisId ?? '');
  const [latestSummary, setLatestSummary] = useState<ValidationSummaryDto | null>(null);
  const [expandedCtx, setExpandedCtx] = useState<string | null>(null);
  const [elapsedSeconds, setElapsedSeconds] = useState(0);

  useEffect(() => {
    if (!runMutation.isPending) {
      setElapsedSeconds(0);
      return;
    }
    const started = Date.now();
    const timer = window.setInterval(() => {
      setElapsedSeconds(Math.floor((Date.now() - started) / 1000));
    }, 1000);
    return () => window.clearInterval(timer);
  }, [runMutation.isPending]);

  const form = useForm<ValidationFormValues>({
    resolver: zodResolver(validationSchema) as Resolver<ValidationFormValues>,
    defaultValues: {
      goal: 'test',
      timeoutSeconds: 120,
      simulateWhenUnavailable: false,
      networkIsolated: true,
    },
  });

  if (!analysisId) {
    return (
      <AppShell
        title="Validation"
        description="Execute Maven validation on representative build contexts in isolated Docker containers."
        breadcrumbs={[{ label: 'Dashboard', to: '/' }, { label: 'Validation' }]}
      >
        <EmptyState
          icon={<ShieldCheck className="h-6 w-6" />}
          title="No analysis selected"
          description="Run an upgrade analysis before executing representative-context validation."
          action={
            <Link to="/connect">
              <Button>Connect Repository</Button>
            </Link>
          }
        />
      </AppShell>
    );
  }

  const onSubmit = async (values: ValidationFormValues) => {
    const response = await runMutation.mutateAsync({
      goal: values.goal,
      timeoutSeconds: values.timeoutSeconds,
      simulateWhenUnavailable: values.simulateWhenUnavailable,
      networkIsolated: values.networkIsolated,
    });
    setLatestSummary(response.summary);
  };

  const summary = latestSummary ?? reportQuery.data?.validationSummary;

  return (
    <AppShell
      title="Validation"
      description="Validate representative build contexts with Maven."
      breadcrumbs={[
        { label: 'Dashboard', to: '/' },
        { label: 'Analysis', to: `/analysis/${encodeURIComponent(analysisId)}` },
        { label: 'Validation' },
      ]}
    >
      <div className="space-y-5">
        <ExpandableSection
          title="How validation statuses work"
          summary="ACTUAL vs SIMULATED vs NOT PERFORMED"
        >
          <ul className="list-inside list-disc space-y-1 text-xs text-slate-600 dark:text-slate-300">
            <li><strong>ACTUAL (Docker)</strong>: Maven ran inside an isolated Docker container.</li>
            <li><strong>SIMULATED (Static)</strong>: Static estimate when Docker is unavailable and simulation is enabled.</li>
            <li><strong>NOT PERFORMED</strong>: Validation did not run. Never treated as a passed build.</li>
          </ul>
        </ExpandableSection>

        <Card>
          <CardHeader>
            <CardTitle>Run Representative-Context Validation</CardTitle>
            <CardDescription>
              Select an allow-listed Maven lifecycle goal and timeout.
            </CardDescription>
          </CardHeader>
          <CardContent>
            <form onSubmit={form.handleSubmit(onSubmit)} noValidate className="space-y-4">
              <div className="grid grid-cols-1 gap-4 sm:grid-cols-2">
                <Select
                  label="Maven Lifecycle Goal"
                  error={form.formState.errors.goal?.message}
                  {...form.register('goal')}
                >
                  <option value="validate">validate</option>
                  <option value="compile">compile</option>
                  <option value="test">test (default)</option>
                  <option value="verify">verify</option>
                </Select>

                <Input
                  label="Timeout (seconds)"
                  type="number"
                  min={5}
                  max={600}
                  hint="Allowed range: 5 to 600 seconds."
                  error={form.formState.errors.timeoutSeconds?.message}
                  {...form.register('timeoutSeconds')}
                />
              </div>

              <div className="flex flex-wrap gap-6 text-sm">
                <label className="inline-flex cursor-pointer items-center gap-2">
                  <input
                    type="checkbox"
                    className="rounded border-slate-300 text-indigo-600 focus:ring-indigo-500"
                    {...form.register('networkIsolated')}
                  />
                  Network isolated container (--network=none)
                </label>

                <label className="inline-flex cursor-pointer items-center gap-2">
                  <input
                    type="checkbox"
                    className="rounded border-slate-300 text-indigo-600 focus:ring-indigo-500"
                    {...form.register('simulateWhenUnavailable')}
                  />
                  Simulate when Docker is unavailable
                </label>
              </div>

              <div className="flex justify-end">
                <Button
                  type="submit"
                  loading={runMutation.isPending}
                  icon={<Play className="h-4 w-4" />}
                >
                  {runMutation.isPending ? 'Running Validation…' : 'Run Validation'}
                </Button>
              </div>
            </form>
          </CardContent>
        </Card>

        {runMutation.isPending && (
          <ProcessingNotice
            title="Validation in progress…"
            detail={`Running Maven goal "${form.watch('goal')}" across representative build context(s).`}
            meta={
              <span className="font-mono tabular-nums text-indigo-800 dark:text-indigo-200">
                Goal: {form.watch('goal')} • Elapsed: {elapsedSeconds}s
                {reportQuery.data?.reduction?.representativeContextCount
                  ? ` • Representatives: ${reportQuery.data.reduction.representativeContextCount}`
                  : ''}
              </span>
            }
          />
        )}

        {runMutation.isError && (
          <ErrorState title="Validation request failed" error={runMutation.error} />
        )}

        {summary && (
          <div className="space-y-4">
            <div className="grid grid-cols-2 gap-3 sm:grid-cols-4 lg:grid-cols-7">
              <Stat label="Representatives" value={summary.totalRepresentatives} />
              <Stat label="ACTUAL" value={summary.actualCount} />
              <Stat label="SIMULATED" value={summary.simulatedCount} />
              <Stat label="NOT_PERFORMED" value={summary.notPerformedCount} />
              <Stat label="Passed" value={summary.passedCount} />
              <Stat label="Failed" value={summary.failedCount} />
              <Stat label="Timed Out" value={summary.timedOutCount} />
            </div>

            {summary.simulatedCount > 0 && (
              <Alert variant="warning" title="Simulated Validation Results Present">
                One or more results are <strong>SIMULATED</strong> static estimates and did not
                execute Maven inside Docker.
              </Alert>
            )}

            {summary.notPerformedCount > 0 && summary.actualCount === 0 && summary.simulatedCount === 0 && (
              <Alert variant="warning" title="Validation Was Not Performed">
                No representative contexts were validated in Docker. Inspect the reason column below
                for details.
              </Alert>
            )}

            <Card>
              <CardHeader>
                <CardTitle>Validation Results</CardTitle>
                <CardDescription>
                  Per-representative outcome, execution mode, duration, exit code, and logs.
                </CardDescription>
              </CardHeader>
              <CardContent className="space-y-3">
                {summary.results.length === 0 ? (
                  <p className="text-sm text-slate-500">
                    Validation has not been executed for this analysis yet.
                  </p>
                ) : (
                  summary.results.map((res) => {
                    const isOpen = expandedCtx === res.contextId;
                    return (
                      <div
                        key={`${res.groupId}-${res.contextId}`}
                        className="rounded-lg border border-slate-200 dark:border-slate-800"
                      >
                        <button
                          type="button"
                          onClick={() => setExpandedCtx(isOpen ? null : res.contextId)}
                          className="flex w-full flex-wrap items-center justify-between gap-3 px-4 py-3 text-left hover:bg-slate-50 dark:hover:bg-slate-900/60"
                        >
                          <div className="flex flex-wrap items-center gap-2">
                            {isOpen ? <ChevronDown className="h-4 w-4 text-slate-500" /> : <ChevronRight className="h-4 w-4 text-slate-500" />}
                            <span className="font-mono text-xs font-semibold">{res.contextId}</span>
                            <ValidationStatusBadge status={res.validationStatus} />
                            <BuildOutcomeBadge outcome={res.buildOutcome} />
                            <span className="font-mono text-xs text-slate-500">goal: {res.goal}</span>
                          </div>
                          <div className="flex items-center gap-3 text-xs text-slate-500 tabular-nums">
                            <span>Duration: {formatDuration(res.durationMs)}</span>
                            <span>Exit: {res.exitCode ?? '—'}</span>
                          </div>
                        </button>

                        {isOpen && (
                          <div className="space-y-3 border-t border-slate-100 px-4 py-4 text-xs dark:border-slate-800">
                            <dl className="grid grid-cols-1 gap-3 sm:grid-cols-2 lg:grid-cols-4">
                              <Detail label="Group ID" value={res.groupId} mono />
                              <Detail label="Members" value={res.memberContextIds.join(', ') || '—'} mono />
                              <Detail label="JDK / Maven" value={`${res.jdkVersion ?? '—'} / ${res.mavenVersion ?? '—'}`} mono />
                              <Detail label="OS" value={res.osName ?? '—'} />
                              <Detail label="Timed Out" value={res.timedOut ? 'Yes' : 'No'} />
                              <Detail label="Command" value={res.command ?? '—'} mono />
                              <Detail label="Active Profiles" value={res.activeProfiles.join(', ') || 'None'} mono />
                              <Detail label="Inactive Profiles" value={res.inactiveProfiles.join(', ') || 'None'} mono />
                            </dl>

                            {res.reason && (
                              <Alert variant={res.validationStatus === 'ACTUAL' && res.buildOutcome === 'SUCCESS' ? 'success' : 'warning'} title="Status Reason">
                                {res.reason}
                              </Alert>
                            )}

                            {res.limitations.length > 0 && (
                              <div>
                                <p className="font-semibold text-slate-700 dark:text-slate-300">Limitations</p>
                                <ul className="mt-1 list-inside list-disc space-y-1 text-slate-600 dark:text-slate-400">
                                  {res.limitations.map((lim, i) => (
                                    <li key={i}>{lim}</li>
                                  ))}
                                </ul>
                              </div>
                            )}

                            {res.stdout && (
                              <div>
                                <p className="font-semibold text-slate-700 dark:text-slate-300">stdout</p>
                                <pre className="mt-1 max-h-60 overflow-auto rounded-lg bg-slate-950 p-3 font-mono text-[11px] text-slate-100">
                                  {res.stdout}
                                </pre>
                              </div>
                            )}

                            {res.stderr && (
                              <div>
                                <p className="font-semibold text-rose-700 dark:text-rose-400">stderr</p>
                                <pre className="mt-1 max-h-60 overflow-auto rounded-lg bg-rose-950 p-3 font-mono text-[11px] text-rose-100">
                                  {res.stderr}
                                </pre>
                              </div>
                            )}
                          </div>
                        )}
                      </div>
                    );
                  })
                )}
              </CardContent>
            </Card>
          </div>
        )}
      </div>
    </AppShell>
  );
}

function Stat({ label, value }: { label: string; value: number }) {
  return (
    <Card>
      <CardContent className="py-3.5">
        <p className="text-[11px] font-medium text-slate-500 dark:text-slate-400">{label}</p>
        <p className="mt-1 text-xl font-bold tabular-nums text-slate-900 dark:text-slate-100">{value}</p>
      </CardContent>
    </Card>
  );
}

function Detail({ label, value, mono = false }: { label: string; value: string; mono?: boolean }) {
  return (
    <div>
      <dt className="text-slate-500 dark:text-slate-400">{label}</dt>
      <dd className={`mt-0.5 break-all text-slate-900 dark:text-slate-100 ${mono ? 'font-mono' : ''}`}>
        {value}
      </dd>
    </div>
  );
}
