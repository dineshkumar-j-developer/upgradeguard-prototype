import { Badge, type BadgeVariant } from './Badge';
import type { DiscoveryDiagnostic } from '../../types/api';

function severityVariant(severity: string): BadgeVariant {
  const s = severity.toUpperCase();
  if (s === 'ERROR' || s === 'FATAL') return 'danger';
  if (s === 'WARN' || s === 'WARNING') return 'warning';
  if (s === 'INFO') return 'info';
  return 'neutral';
}

export function DiagnosticsList({
  diagnostics,
  emptyMessage = 'No diagnostics reported.',
}: {
  diagnostics: DiscoveryDiagnostic[];
  emptyMessage?: string;
}) {
  if (!diagnostics || diagnostics.length === 0) {
    return <p className="text-sm text-slate-500 dark:text-slate-400">{emptyMessage}</p>;
  }

  return (
    <ul className="divide-y divide-slate-100 rounded-lg border border-slate-200 bg-white dark:divide-slate-800 dark:border-slate-800 dark:bg-slate-950/60">
      {diagnostics.map((d, idx) => (
        <li key={`${d.sourceFile ?? 'global'}-${d.severity}-${idx}`} className="flex flex-col gap-1 px-4 py-3 sm:flex-row sm:items-start sm:gap-3">
          <Badge variant={severityVariant(d.severity)} className="w-fit shrink-0">
            {d.severity}
          </Badge>
          <div className="min-w-0 flex-1 space-y-0.5">
            <p className="text-sm text-slate-800 dark:text-slate-200 break-words">{d.message}</p>
            {d.sourceFile && (
              <p className="font-mono text-xs text-slate-500 dark:text-slate-400">{d.sourceFile}</p>
            )}
          </div>
        </li>
      ))}
    </ul>
  );
}
