import { useEffect, useState } from 'react';
import { Link, useParams } from 'react-router-dom';
import { useForm, type Resolver } from 'react-hook-form';
import { zodResolver } from '@hookform/resolvers/zod';
import { Play, ShieldCheck, ChevronDown, ChevronRight, Square } from 'lucide-react';
import { AppShell } from '../components/layout/AppShell';
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '../components/ui/Card';
import { Button } from '../components/ui/Button';
import { Input, Select } from '../components/ui/Field';
import { Alert } from '../components/ui/Alert';
import { EmptyState, ErrorState, ProcessingNotice } from '../components/ui/Feedback';
import { ExpandableSection } from '../components/ui/ExpandableSection';
import {
  BuildOutcomeBadge,
  ValidationRunStatusBadge,
  ValidationStatusBadge,
} from '../components/status/StatusBadge';
import {
  isActiveValidationStatus,
  useAnalysisReport,
} from '../api/queries';
import { useValidationRuns } from '../context/ValidationRunContext';
import { useSession } from '../context/SessionContext';
import { validationSchema, type ValidationFormValues } from '../utils/validation';
import { formatDuration } from '../utils/format';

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
  const {
    startingByAnalysis,
    cancellingByRunId,
    startRun,
    cancelRun,
    getLatestRunForAnalysis,
    syncLatestRunForAnalysis,
  } = useValidationRuns();

  const [expandedCtx, setExpandedCtx] = useState<string | null>(null);
  const [elapsedSeconds, setElapsedSeconds] = useState(0);
  const [confirmingStop, setConfirmingStop] = useState(false);
  const [startError, setStartError] = useState<unknown>(null);
  const [cancelError, setCancelError] = useState<unknown>(null);

  useEffect(() => {
    if (!analysisId) return;
    syncLatestRunForAnalysis(analysisId).catch(() => {});
  }, [analysisId, syncLatestRunForAnalysis]);

  const activeRun = getLatestRunForAnalysis(analysisId);
  const isStarting = analysisId ? Boolean(startingByAnalysis[analysisId]) : false;
  const isCancelling = activeRun ? Boolean(cancellingByRunId[activeRun.runId]) : false;
  const isRunActive = isActiveValidationStatus(activeRun?.status);
  const isCancellationRequested =
    activeRun?.status === 'CANCELLATION_REQUESTED' ||
    Boolean(activeRun?.cancellationRequested) ||
    isCancelling;

  useEffect(() => {
    if (!isRunActive || !activeRun?.startedAt) {
      setElapsedSeconds(0);
      return;
    }
    const startedMs = new Date(activeRun.startedAt).getTime();
    const updateElapsed = () => {
      setElapsedSeconds(Math.max(0, Math.floor((Date.now() - startedMs) / 1000)));
    };
    updateElapsed();
    const timer = window.setInterval(updateElapsed, 1000);
    return () => window.clearInterval(timer);
  }, [isRunActive, activeRun?.startedAt]);

  const form = useForm<ValidationFormValues>({
    resolver: zodResolver(validationSchema) as Resolver<ValidationFormValues>,
    defaultValues: {
      goal: 'test',
      unlimitedTimeout: false,
      timeoutSeconds: 600,
      simulateWhenUnavailable: false,
      networkIsolated: true,
    },
  });

  const watchedUnlimited = form.watch('unlimitedTimeout');
  const watchedTimeout = form.watch('timeoutSeconds');
  const watchedGoal = form.watch('goal');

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
    setConfirmingStop(false);
    setStartError(null);
    setCancelError(null);
    try {
      await startRun(analysisId, {
        goal: values.goal,
        unlimitedTimeout: values.unlimitedTimeout,
        timeoutSeconds: values.unlimitedTimeout ? null : values.timeoutSeconds,
        simulateWhenUnavailable: values.simulateWhenUnavailable,
        networkIsolated: values.networkIsolated,
      });
    } catch (err) {
      setStartError(err);
    }
  };

  const handleConfirmStop = async () => {
    if (!activeRun || isCancellationRequested || isCancelling) {
      return;
    }
    setConfirmingStop(false);
    setCancelError(null);
    try {
      await cancelRun(activeRun.analysisId, activeRun.runId);
    } catch (err) {
      setCancelError(err);
    }
  };

  const selectedTimeoutLabel = watchedUnlimited
    ? 'Unlimited (no artificial timeout)'
    : watchedTimeout && Number(watchedTimeout) >= 1
    ? `${watchedTimeout} seconds`
    : 'Not set';

  const summary =
    activeRun?.summary && ((activeRun.summary.results?.length ?? 0) > 0 || isRunActive)
      ? activeRun.summary
      : reportQuery.data?.validationSummary;

  const isBusy = isStarting || isRunActive;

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
          summary="ACTUAL vs SIMULATED vs NOT PERFORMED & run states"
        >
          <ul className="list-inside list-disc space-y-1 text-xs text-slate-600 dark:text-slate-300">
            <li><strong>ACTUAL (Docker)</strong>: Maven ran inside an isolated Docker container.</li>
            <li><strong>SIMULATED (Static)</strong>: Static estimate when Docker is unavailable and simulation is enabled.</li>
            <li><strong>NOT PERFORMED</strong>: Validation did not run. Never treated as a passed build.</li>
            <li><strong>Run states</strong>: QUEUED, RUNNING, CANCELLATION REQUESTED, CANCELLED, PASS, FAIL, TIMEOUT, ERROR.</li>
          </ul>
        </ExpandableSection>

        <Card>
          <CardHeader>
            <CardTitle>Run Representative-Context Validation</CardTitle>
            <CardDescription>
              Select an allow-listed Maven lifecycle goal and configure the execution timeout.
            </CardDescription>
          </CardHeader>
          <CardContent>
            <form onSubmit={form.handleSubmit(onSubmit)} noValidate className="space-y-4">
              <div className="grid grid-cols-1 gap-4 sm:grid-cols-2">
                <Select
                  label="Maven Lifecycle Goal"
                  error={form.formState.errors.goal?.message}
                  disabled={isBusy}
                  {...form.register('goal')}
                >
                  <option value="validate">validate</option>
                  <option value="compile">compile</option>
                  <option value="test">test (default)</option>
                  <option value="verify">verify</option>
                </Select>

                <div className="space-y-2">
                  <Input
                    label="Timeout (seconds)"
                    type="number"
                    min={1}
                    step={1}
                    disabled={isBusy || watchedUnlimited}
                    hint={
                      watchedUnlimited
                        ? 'Unlimited timeout enabled — no artificial execution limit will be applied.'
                        : 'Default: 600 seconds. Enter any positive whole number of seconds.'
                    }
                    error={watchedUnlimited ? undefined : form.formState.errors.timeoutSeconds?.message}
                    {...form.register('timeoutSeconds')}
                  />
                  <label className="inline-flex cursor-pointer items-center gap-2 text-xs text-slate-700 dark:text-slate-300">
                    <input
                      type="checkbox"
                      disabled={isBusy}
                      className="rounded border-slate-300 text-indigo-600 focus:ring-indigo-500"
                      {...form.register('unlimitedTimeout')}
                    />
                    Unlimited timeout
                  </label>
                </div>
              </div>

              <div className="flex flex-wrap gap-6 text-sm">
                <label className="inline-flex cursor-pointer items-center gap-2">
                  <input
                    type="checkbox"
                    disabled={isBusy}
                    className="rounded border-slate-300 text-indigo-600 focus:ring-indigo-500"
                    {...form.register('networkIsolated')}
                  />
                  Network isolated container (--network=none)
                </label>

                <label className="inline-flex cursor-pointer items-center gap-2">
                  <input
                    type="checkbox"
                    disabled={isBusy}
                    className="rounded border-slate-300 text-indigo-600 focus:ring-indigo-500"
                    {...form.register('simulateWhenUnavailable')}
                  />
                  Simulate when Docker is unavailable
                </label>
              </div>

              <div className="flex flex-wrap items-center justify-between gap-3 border-t border-slate-100 pt-3 dark:border-slate-800">
                <p className="text-xs text-slate-600 dark:text-slate-400">
                  Selected timeout:{' '}
                  <span className="font-mono font-semibold text-slate-900 dark:text-slate-100">
                    {selectedTimeoutLabel}
                  </span>
                </p>
                <Button
                  type="submit"
                  loading={isStarting}
                  disabled={isRunActive}
                  icon={<Play className="h-4 w-4" />}
                >
                  {isRunActive ? 'Validation Running…' : isStarting ? 'Starting…' : 'Run Validation'}
                </Button>
              </div>
            </form>
          </CardContent>
        </Card>

        {activeRun && (isRunActive || isStarting) && (
          <div className="space-y-3">
            <ProcessingNotice
              title={
                isCancellationRequested
                  ? 'Cancellation requested…'
                  : activeRun.status === 'QUEUED'
                  ? 'Validation queued…'
                  : 'Validation in progress…'
              }
              detail={
                isCancellationRequested
                  ? 'Stopping active Docker container(s), terminating Maven processes, and preventing pending contexts from starting.'
                  : `Running Maven goal "${activeRun.goal ?? watchedGoal}" across representative build context(s).`
              }
              meta={
                <div className="flex flex-wrap items-center justify-between gap-3">
                  <span className="flex flex-wrap items-center gap-2 font-mono tabular-nums text-indigo-800 dark:text-indigo-200">
                    <ValidationRunStatusBadge
                      status={isCancellationRequested ? 'CANCELLATION_REQUESTED' : activeRun.status}
                    />
                    {activeRun.stage && (
                      <span className="rounded bg-indigo-100 px-1.5 py-0.5 text-[11px] font-semibold text-indigo-900 dark:bg-indigo-900/60 dark:text-indigo-100">
                        Stage: {activeRun.stage}
                      </span>
                    )}
                    {activeRun.currentContextId && (
                      <span>• Context: {activeRun.currentContextId}</span>
                    )}
                    <span>Goal: {activeRun.goal}</span>
                    <span>
                      • Timeout: {activeRun.unlimitedTimeout ? 'Unlimited' : `${activeRun.timeoutSeconds}s`}
                    </span>
                    <span>• Elapsed: {elapsedSeconds}s</span>
                    {activeRun.lastActivityAt && (
                      <span>
                        • Last activity:{' '}
                        {Math.max(
                          0,
                          Math.floor((Date.now() - new Date(activeRun.lastActivityAt).getTime()) / 1000),
                        )}
                        s ago
                      </span>
                    )}
                    <span>
                      • Completed: {activeRun.completedRepresentatives}/{activeRun.totalRepresentatives}
                    </span>
                  </span>

                  <div className="flex items-center gap-2">
                    {confirmingStop && !isCancellationRequested ? (
                      <>
                        <span className="text-xs font-medium text-amber-800 dark:text-amber-200">
                          Stop active validation?
                        </span>
                        <Button
                          type="button"
                          size="sm"
                          variant="danger"
                          loading={isCancelling}
                          onClick={handleConfirmStop}
                        >
                          Confirm Stop
                        </Button>
                        <Button
                          type="button"
                          size="sm"
                          variant="outline"
                          onClick={() => setConfirmingStop(false)}
                        >
                          Keep Running
                        </Button>
                      </>
                    ) : (
                      <Button
                        type="button"
                        size="sm"
                        variant="danger"
                        disabled={isCancellationRequested || isCancelling}
                        onClick={() => setConfirmingStop(true)}
                        icon={<Square className="h-3.5 w-3.5" />}
                      >
                        {isCancellationRequested ? 'Cancellation Requested' : 'Stop Validation'}
                      </Button>
                    )}
                  </div>
                </div>
              }
            />
            {activeRun.latestLogLines && activeRun.latestLogLines.length > 0 && (
              <div className="rounded-lg border border-slate-200 bg-slate-950 p-3 dark:border-slate-800">
                <p className="mb-1.5 text-[11px] font-semibold uppercase tracking-wide text-slate-400">
                  Latest Maven Output (live tail)
                </p>
                <pre className="max-h-48 overflow-auto font-mono text-[11px] text-slate-100">
                  {activeRun.latestLogLines.join('\n')}
                </pre>
              </div>
            )}
          </div>
        )}

        {activeRun && !isRunActive && (
          <div className="flex flex-wrap items-center justify-between gap-2 rounded-lg border border-slate-200 bg-slate-50 px-4 py-2.5 text-xs dark:border-slate-800 dark:bg-slate-900/50">
            <div className="flex flex-wrap items-center gap-2">
              <span className="font-medium text-slate-700 dark:text-slate-300">Latest Run:</span>
              <ValidationRunStatusBadge status={activeRun.status} />
              <span className="font-mono text-slate-500">
                Timeout: {activeRun.unlimitedTimeout ? 'Unlimited' : `${activeRun.timeoutSeconds}s`}
              </span>
              {activeRun.message && (
                <span className="text-slate-600 dark:text-slate-400">• {activeRun.message}</span>
              )}
            </div>
            <span className="font-mono text-slate-500">{activeRun.runId}</span>
          </div>
        )}

        {Boolean(startError) && (
          <ErrorState title="Validation request failed" error={startError} />
        )}

        {Boolean(cancelError) && (
          <ErrorState title="Cancellation request failed" error={cancelError} />
        )}

        {summary && (
          <div className="space-y-4">
            <div className="grid grid-cols-2 gap-3 sm:grid-cols-4 lg:grid-cols-9">
              <Stat label="Representatives" value={summary.totalRepresentatives} />
              <Stat label="ACTUAL" value={summary.actualCount} />
              <Stat label="SIMULATED" value={summary.simulatedCount} />
              <Stat label="NOT_PERFORMED" value={summary.notPerformedCount} />
              <Stat label="Passed" value={summary.passedCount} />
              <Stat label="Failed" value={summary.failedCount} />
              <Stat label="Timed Out" value={summary.timedOutCount} />
              <Stat label="Cancelled" value={summary.cancelledCount ?? 0} />
              <Stat label="Errors" value={summary.errorCount ?? 0} />
            </div>

            {summary.simulatedCount > 0 && (
              <Alert variant="warning" title="Simulated Validation Results Present">
                One or more results are <strong>SIMULATED</strong> static estimates and did not
                execute Maven inside Docker.
              </Alert>
            )}

            {(summary.cancelledCount ?? 0) > 0 && (
              <Alert variant="warning" title="Validation Cancelled">
                Validation was cancelled. Completed results and captured logs are preserved below.
              </Alert>
            )}

            {summary.notPerformedCount > 0 &&
              summary.actualCount === 0 &&
              summary.simulatedCount === 0 &&
              (summary.cancelledCount ?? 0) === 0 && (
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
                            {isOpen ? (
                              <ChevronDown className="h-4 w-4 text-slate-500" />
                            ) : (
                              <ChevronRight className="h-4 w-4 text-slate-500" />
                            )}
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
                              <Alert
                                variant={
                                  res.validationStatus === 'ACTUAL' && res.buildOutcome === 'SUCCESS'
                                    ? 'success'
                                    : 'warning'
                                }
                                title="Status Reason"
                              >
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
