import React from 'react';
import { RefreshCw, AlertTriangle } from 'lucide-react';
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
    <div className="flex flex-col items-center justify-center rounded-xl border border-dashed border-slate-300 bg-white px-6 py-12 text-center dark:border-slate-700 dark:bg-slate-900/50">
      {icon && (
        <div className="mb-3 flex h-12 w-12 items-center justify-center rounded-full bg-slate-100 text-slate-500 dark:bg-slate-800 dark:text-slate-400">
          {icon}
        </div>
      )}
      <h3 className="text-base font-semibold text-slate-900 dark:text-slate-100">{title}</h3>
      <p className="mt-1.5 max-w-md text-sm text-slate-500 dark:text-slate-400">{description}</p>
      {action && <div className="mt-5">{action}</div>}
    </div>
  );
}

export function ErrorState({
  title = 'Failed to load data',
  error,
  onRetry,
}: {
  title?: string;
  error: unknown;
  onRetry?: () => void;
}) {
  const apiError = error instanceof ApiError ? error : null;
  const message =
    error instanceof Error ? error.message : 'An unexpected error occurred while contacting the backend.';
  const fieldErrors = apiError ? Object.entries(apiError.errors) : [];

  return (
    <div
      role="alert"
      className="rounded-xl border border-rose-200 bg-rose-50/70 p-6 dark:border-rose-900/70 dark:bg-rose-950/30"
    >
      <div className="flex items-start gap-3">
        <AlertTriangle className="mt-0.5 h-5 w-5 shrink-0 text-rose-600 dark:text-rose-400" aria-hidden="true" />
        <div className="min-w-0 flex-1 space-y-2">
          <div className="flex flex-wrap items-center gap-2">
            <h3 className="text-base font-semibold text-rose-900 dark:text-rose-100">{title}</h3>
            {apiError && apiError.status > 0 && (
              <span className="rounded bg-rose-200/70 px-1.5 py-0.5 font-mono text-xs text-rose-900 dark:bg-rose-900/60 dark:text-rose-200">
                HTTP {apiError.status}
              </span>
            )}
          </div>
          <p className="text-sm text-rose-800 dark:text-rose-200">{message}</p>

          {fieldErrors.length > 0 && (
            <ul className="list-inside list-disc space-y-1 text-xs text-rose-800 dark:text-rose-200">
              {fieldErrors.map(([field, msg]) => (
                <li key={field}>
                  <span className="font-mono font-medium">{field}</span>: {msg}
                </li>
              ))}
            </ul>
          )}

          {apiError && apiError.diagnostics.length > 0 && (
            <div className="pt-2">
              <DiagnosticsList diagnostics={apiError.diagnostics} />
            </div>
          )}

          {onRetry && (
            <div className="pt-2">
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
