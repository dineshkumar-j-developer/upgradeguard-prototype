import React, { useState } from 'react';
import { RefreshCw, AlertTriangle, Loader2, ChevronDown, ChevronRight } from 'lucide-react';
import { cn } from '../../utils/cn';
import { Button } from './Button';
import { ApiError } from '../../api/client';
import { DiagnosticsList } from './DiagnosticsList';

export function Skeleton({ className }: { className?: string }) {
  return (
    <div
      className={cn('animate-pulse rounded-md bg-slate-200/80 dark:bg-slate-800', className)}
      aria-hidden="true"
    />
  );
}

export function PageSkeleton() {
  return (
    <div className="space-y-6" aria-busy="true" aria-label="Loading">
      <div className="grid grid-cols-1 gap-4 sm:grid-cols-2 lg:grid-cols-4">
        {[1, 2, 3, 4].map((i) => (
          <Skeleton key={i} className="h-24 rounded-xl" />
        ))}
      </div>
      <Skeleton className="h-64 rounded-xl" />
      <Skeleton className="h-48 rounded-xl" />
    </div>
  );
}

export function ProcessingNotice({
  title,
  detail,
  meta,
}: {
  title: string;
  detail?: string;
  meta?: React.ReactNode;
}) {
  return (
    <div
      role="status"
      aria-live="polite"
      className="flex items-start gap-3 rounded-xl border border-indigo-200 bg-indigo-50/70 px-4 py-3.5 text-sm text-indigo-950 dark:border-indigo-900/70 dark:bg-indigo-950/30 dark:text-indigo-100"
    >
      <Loader2 className="mt-0.5 h-4 w-4 shrink-0 animate-spin text-indigo-600 dark:text-indigo-400" aria-hidden="true" />
      <div className="min-w-0 flex-1 space-y-1">
        <p className="font-medium">{title}</p>
        {detail && <p className="text-xs text-indigo-800/90 dark:text-indigo-200/90">{detail}</p>}
        {meta && <div className="pt-1 text-xs">{meta}</div>}
      </div>
    </div>
  );
}

export function EmptyState({
  icon,
  title,
  description,
  action,
}: {
  icon?: React.ReactNode;
  title: string;
  description: string;
  action?: React.ReactNode;
}) {
  return (
    <div className="flex flex-col items-center justify-center rounded-xl border border-dashed border-slate-300 bg-white px-6 py-10 text-center dark:border-slate-700 dark:bg-slate-900/50">
      {icon && (
        <div className="mb-3 flex h-11 w-11 items-center justify-center rounded-full bg-slate-100 text-slate-500 dark:bg-slate-800 dark:text-slate-400">
          {icon}
        </div>
      )}
      <h3 className="text-base font-semibold text-slate-900 dark:text-slate-100">{title}</h3>
      <p className="mt-1 max-w-md text-sm text-slate-500 dark:text-slate-400">{description}</p>
      {action && <div className="mt-4">{action}</div>}
    </div>
  );
}

function getFriendlyErrorSummary(error: unknown, rawMessage: string): {
  summary: string;
  hasExtraDetails: boolean;
} {
  const lower = rawMessage.toLowerCase();
  const apiError = error instanceof ApiError ? error : null;

  if (apiError?.isNetworkError || lower.includes('connection refused') || lower.includes('failed to fetch')) {
    return {
      summary: 'Cannot connect to the backend. Make sure the server is running.',
      hasExtraDetails: true,
    };
  }
  if (lower.includes('non-resolvable parent pom')) {
    return {
      summary: 'Could not resolve the Maven parent POM. Check repository access and dependency availability.',
      hasExtraDetails: true,
    };
  }
  if (lower.includes('rate limit') || apiError?.status === 429) {
    return {
      summary: 'GitHub API rate limit reached. Try again later or configure a GitHub token on the backend.',
      hasExtraDetails: true,
    };
  }
  if (apiError?.status === 404) {
    return {
      summary: 'The requested project or analysis was not found. If the backend restarted, re-run discovery.',
      hasExtraDetails: rawMessage.length > 0,
    };
  }
  if (lower.includes('timeout') || lower.includes('timed out') || apiError?.status === 504) {
    return {
      summary: 'The operation timed out before completing. Try increasing the timeout or reducing scope.',
      hasExtraDetails: true,
    };
  }

  return {
    summary: rawMessage,
    hasExtraDetails: Boolean(apiError && (apiError.status > 0 || apiError.diagnostics.length > 0)),
  };
}

export function ErrorState({
  title = 'Request failed',
  error,
  onRetry,
}: {
  title?: string;
  error: unknown;
  onRetry?: () => void;
}) {
  const [showDetails, setShowDetails] = useState(false);
  const apiError = error instanceof ApiError ? error : null;
  const rawMessage =
    error instanceof Error ? error.message : 'An unexpected error occurred while contacting the backend.';
  const fieldErrors = apiError ? Object.entries(apiError.errors) : [];
  const { summary, hasExtraDetails } = getFriendlyErrorSummary(error, rawMessage);
  const showRawSeparate = summary !== rawMessage;

  return (
    <div
      role="alert"
      className="rounded-xl border border-rose-200 bg-rose-50/70 p-5 dark:border-rose-900/70 dark:bg-rose-950/30"
    >
      <div className="flex items-start gap-3">
        <AlertTriangle className="mt-0.5 h-5 w-5 shrink-0 text-rose-600 dark:text-rose-400" aria-hidden="true" />
        <div className="min-w-0 flex-1 space-y-2">
          <div className="flex flex-wrap items-center gap-2">
            <h3 className="text-sm font-semibold text-rose-900 dark:text-rose-100">{title}</h3>
            {apiError && apiError.status > 0 && (
              <span className="rounded bg-rose-200/70 px-1.5 py-0.5 font-mono text-[11px] text-rose-900 dark:bg-rose-900/60 dark:text-rose-200">
                HTTP {apiError.status}
              </span>
            )}
          </div>
          <p className="text-sm text-rose-800 dark:text-rose-200">{summary}</p>

          {fieldErrors.length > 0 && (
            <ul className="list-inside list-disc space-y-1 text-xs text-rose-800 dark:text-rose-200">
              {fieldErrors.map(([field, msg]) => (
                <li key={field}>
                  <span className="font-mono font-medium">{field}</span>: {msg}
                </li>
              ))}
            </ul>
          )}

          {(showRawSeparate || (apiError && apiError.diagnostics.length > 0) || hasExtraDetails) && (
            <div className="pt-1">
              <button
                type="button"
                aria-expanded={showDetails}
                onClick={() => setShowDetails((prev) => !prev)}
                className="inline-flex items-center gap-1 text-xs font-medium text-rose-800 hover:underline focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-rose-500 dark:text-rose-300"
              >
                {showDetails ? <ChevronDown className="h-3.5 w-3.5" /> : <ChevronRight className="h-3.5 w-3.5" />}
                Technical details
              </button>

              {showDetails && (
                <div className="mt-2 space-y-2 rounded-lg border border-rose-200/80 bg-white/80 p-3 text-xs dark:border-rose-900/60 dark:bg-slate-950/60">
                  <p className="break-words font-mono text-rose-900 dark:text-rose-200">{rawMessage}</p>
                  {apiError && apiError.diagnostics.length > 0 && (
                    <DiagnosticsList diagnostics={apiError.diagnostics} />
                  )}
                </div>
              )}
            </div>
          )}

          {onRetry && (
            <div className="pt-1">
              <Button variant="outline" size="sm" onClick={onRetry} icon={<RefreshCw className="h-3.5 w-3.5" />}>
                Retry
              </Button>
            </div>
          )}
        </div>
      </div>
    </div>
  );
}
