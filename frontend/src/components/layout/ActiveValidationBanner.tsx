import { useState } from 'react';
import { Link } from 'react-router-dom';
import { Loader2, Square } from 'lucide-react';
import { useValidationRuns } from '../../context/ValidationRunContext';
import { ValidationRunStatusBadge } from '../status/StatusBadge';
import { Button } from '../ui/Button';

/**
 * Persistent global indicator shown across all routes whenever one or more
 * upgrade validation runs are active in the backend.
 */
export function ActiveValidationBanner() {
  const { activeRuns, cancellingByRunId, cancelRun } = useValidationRuns();
  const [confirmingRunId, setConfirmingRunId] = useState<string | null>(null);

  if (activeRuns.length === 0) {
    return null;
  }

  return (
    <div
      role="region"
      aria-label="Active upgrade validations"
      className="border-b border-indigo-200 bg-indigo-50/90 px-4 py-2 text-xs text-indigo-950 sm:px-6 lg:px-8 dark:border-indigo-900 dark:bg-indigo-950/70 dark:text-indigo-100"
    >
      <div className="mx-auto flex max-w-[1400px] flex-col gap-2">
        {activeRuns.map((run) => {
          const isCancelRequested =
            run.status === 'CANCELLATION_REQUESTED' ||
            run.cancellationRequested ||
            Boolean(cancellingByRunId[run.runId]);
          const repoLabel = run.repositoryUrl
            ? run.repositoryUrl.replace(/^https?:\/\/github\.com\//i, '')
            : run.analysisId.slice(0, 8);

          return (
            <div
              key={run.runId}
              className="flex flex-wrap items-center justify-between gap-2"
            >
              <div className="flex flex-wrap items-center gap-2">
                <Loader2 className="h-3.5 w-3.5 animate-spin text-indigo-600 dark:text-indigo-300" aria-hidden="true" />
                <span className="font-semibold">
                  Upgrade Validation {isCancelRequested ? 'Stopping' : 'Running'} —{' '}
                  <span className="tabular-nums">
                    {run.completedRepresentatives}/{run.totalRepresentatives}
                  </span>{' '}
                  contexts completed
                </span>
                <ValidationRunStatusBadge status={isCancelRequested ? 'CANCELLATION_REQUESTED' : run.status} />
                {run.stage && (
                  <span className="rounded bg-indigo-100 px-1.5 py-0.5 font-mono text-[10px] font-semibold text-indigo-800 dark:bg-indigo-900/70 dark:text-indigo-200">
                    {run.stage}
                  </span>
                )}
                <span className="font-mono text-[11px] text-indigo-800 dark:text-indigo-300">
                  {repoLabel}
                </span>
                {run.currentContextId && (
                  <span className="font-mono text-[11px] text-slate-600 dark:text-slate-300">
                    • current: {run.currentContextId}
                  </span>
                )}
              </div>

              <div className="flex flex-wrap items-center gap-2">
                <Link
                  to={`/analysis/${encodeURIComponent(run.analysisId)}/validation`}
                  className="rounded-md border border-indigo-300 bg-white px-2.5 py-1 text-[11px] font-medium text-indigo-900 hover:bg-indigo-100 dark:border-indigo-700 dark:bg-indigo-900/60 dark:text-indigo-100"
                >
                  View Validation
                </Link>

                {confirmingRunId === run.runId && !isCancelRequested ? (
                  <>
                    <Button
                      type="button"
                      size="sm"
                      variant="danger"
                      onClick={() => {
                        setConfirmingRunId(null);
                        cancelRun(run.analysisId, run.runId).catch(() => {});
                      }}
                    >
                      Confirm Stop
                    </Button>
                    <Button
                      type="button"
                      size="sm"
                      variant="outline"
                      onClick={() => setConfirmingRunId(null)}
                    >
                      Keep Running
                    </Button>
                  </>
                ) : (
                  <Button
                    type="button"
                    size="sm"
                    variant="danger"
                    disabled={isCancelRequested}
                    onClick={() => setConfirmingRunId(run.runId)}
                    icon={<Square className="h-3 w-3" />}
                  >
                    {isCancelRequested ? 'Cancellation Requested' : 'Stop Validation'}
                  </Button>
                )}
              </div>
            </div>
          );
        })}
      </div>
    </div>
  );
}
