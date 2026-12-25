import { useEffect, useState } from 'react';
import { Link, useParams } from 'react-router-dom';
import { ChevronDown, ChevronRight, Fingerprint } from 'lucide-react';
import { AppShell } from '../components/layout/AppShell';
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '../components/ui/Card';
import { Button } from '../components/ui/Button';
import { Badge } from '../components/ui/Badge';
import { EmptyState, ErrorState, PageSkeleton } from '../components/ui/Feedback';
import { InfoTip } from '../components/ui/Tooltip';
import { ExpandableSection } from '../components/ui/ExpandableSection';
import { ResolutionStatusBadge } from '../components/status/StatusBadge';
import { useGroups, useSignatures } from '../api/queries';
import { useSession } from '../context/SessionContext';
import { formatPercent, shortHash } from '../utils/format';

export function ImpactSignaturesPage() {
  const { analysisId: routeAnalysisId } = useParams<{ analysisId: string }>();
  const { activeAnalysisId, setActiveAnalysisId } = useSession();
  const analysisId = routeAnalysisId ?? activeAnalysisId ?? undefined;

  useEffect(() => {
    if (routeAnalysisId && routeAnalysisId !== activeAnalysisId) {
      setActiveAnalysisId(routeAnalysisId);
    }
  }, [routeAnalysisId, activeAnalysisId, setActiveAnalysisId]);

  const signaturesQuery = useSignatures(analysisId);
  const groupsQuery = useGroups(analysisId);
  const [expandedSig, setExpandedSig] = useState<string | null>(null);

  if (!analysisId) {
    return (
      <AppShell
        title="Impact Signatures"
        description="Inspect canonical SHA-256 impact signatures, context equivalence groups, and reduction metrics."
        breadcrumbs={[{ label: 'Dashboard', to: '/' }, { label: 'Impact Signatures' }]}
      >
        <EmptyState
          icon={<Fingerprint className="h-6 w-6" />}
          title="No analysis selected"
          description="Run an upgrade analysis to view impact signatures and context reduction groups."
          action={
            <Link to="/connect">
              <Button>Connect Repository</Button>
            </Link>
          }
        />
      </AppShell>
    );
  }

  const sigData = signaturesQuery.data;
  const reduction = groupsQuery.data?.reduction;

  return (
    <AppShell
      title="Impact Signatures & Context Groups"
      description="Equivalent build contexts grouped by dependency impact."
      breadcrumbs={[
        { label: 'Dashboard', to: '/' },
        { label: 'Analysis', to: `/analysis/${encodeURIComponent(analysisId)}` },
        { label: 'Impact Signatures' },
      ]}
    >
      {(signaturesQuery.isLoading || groupsQuery.isLoading) && <PageSkeleton />}
      {signaturesQuery.isError && (
        <ErrorState
          title="Failed to load impact signatures"
          error={signaturesQuery.error}
          onRetry={() => signaturesQuery.refetch()}
        />
      )}
      {groupsQuery.isError && (
        <ErrorState
          title="Failed to load context groups"
          error={groupsQuery.error}
          onRetry={() => groupsQuery.refetch()}
        />
      )}

      {reduction && (
        <div className="space-y-6">
          <div className="grid grid-cols-2 gap-4 lg:grid-cols-5">
            <Metric label="Original Contexts" value={String(reduction.originalContextCount)} />
            <Metric
              label="Distinct Signatures"
              value={String(reduction.distinctSignatureCount)}
              tip="Identifies the dependency changes observed in a build context."
            />
            <Metric label="Context Groups" value={String(reduction.groupCount)} />
            <Metric
              label="Representatives"
              value={String(reduction.representativeContextCount)}
              tip="One representative context selected per group for Maven validation."
            />
            <Metric
              label="Reduction"
              value={`${reduction.reductionCount} (${formatPercent(reduction.reductionPercentage)})`}
              tip="Reduces validation cost by skipping redundant contexts with identical impact signatures."
            />
          </div>

          {reduction.limitations.length > 0 && (
            <ExpandableSection
              title="Equivalence scope & limitations"
              summary="Only representative contexts are tested"
            >
              <p className="mb-2 text-xs text-slate-600 dark:text-slate-300">
                Only representative contexts are tested. Other contexts in the same group are not individually verified.
              </p>
              <ul className="list-inside list-disc space-y-1 text-xs text-slate-600 dark:text-slate-400">
                {reduction.limitations.map((lim, idx) => (
                  <li key={idx}>{lim}</li>
                ))}
              </ul>
            </ExpandableSection>
          )}

          <Card>
            <CardHeader>
              <CardTitle>Context Equivalence Groups</CardTitle>
              <CardDescription>
                Contexts with identical impact signatures share one representative for validation.
              </CardDescription>
            </CardHeader>
            <CardContent>
              {reduction.groups.length === 0 ? (
                <p className="text-sm text-slate-500">No context groups returned by the backend.</p>
              ) : (
                <div className="overflow-x-auto rounded-lg border border-slate-200 dark:border-slate-800">
                  <table className="min-w-full divide-y divide-slate-200 text-sm dark:divide-slate-800">
                    <thead className="bg-slate-50 text-left text-xs font-semibold uppercase tracking-wide text-slate-500 dark:bg-slate-900 dark:text-slate-400">
                      <tr>
                        <th className="px-3 py-2.5">Group ID</th>
                        <th className="px-3 py-2.5">Representative</th>
                        <th className="px-3 py-2.5">Members</th>
                        <th className="px-3 py-2.5">Before / After</th>
                        <th className="px-3 py-2.5">Signature Hash</th>
                        <th className="px-3 py-2.5">Selection Reason</th>
                      </tr>
                    </thead>
                    <tbody className="divide-y divide-slate-100 dark:divide-slate-800">
                      {reduction.groups.map((grp) => (
                        <tr key={grp.groupId} className="align-top">
                          <td className="px-3 py-2.5 font-mono text-xs font-semibold">{grp.groupId}</td>
                          <td className="px-3 py-2.5">
                            <Badge variant="info" className="font-mono">{grp.representativeContextId}</Badge>
                          </td>
                          <td className="px-3 py-2.5">
                            <div className="flex flex-wrap gap-1">
                              {grp.memberContextIds.map((m) => (
                                <Badge key={m} variant="neutral" className="font-mono">{m}</Badge>
                              ))}
                            </div>
                          </td>
                          <td className="px-3 py-2.5 whitespace-nowrap">
                            <div className="flex items-center gap-1">
                              <ResolutionStatusBadge status={grp.beforeStatus} />
                              <span className="text-xs text-slate-400">→</span>
                              <ResolutionStatusBadge status={grp.afterStatus} />
                            </div>
                          </td>
                          <td className="px-3 py-2.5 font-mono text-xs" title={grp.signatureHash}>
                            {shortHash(grp.signatureHash, 16)}
                          </td>
                          <td className="px-3 py-2.5 text-xs text-slate-600 dark:text-slate-400">
                            {grp.representativeSelectionReason ?? '—'}
                            {grp.equivalenceNote && (
                              <p className="mt-1 text-[11px] text-slate-500">{grp.equivalenceNote}</p>
                            )}
                          </td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                </div>
              )}
            </CardContent>
          </Card>
        </div>
      )}

      {sigData && (
        <Card className="mt-6">
          <CardHeader>
            <CardTitle>Per-Context Impact Signatures ({sigData.signatureCount})</CardTitle>
            <CardDescription>
              {sigData.distinctSignatureCount} distinct signature hash(es) across {sigData.signatureCount} context(s).
            </CardDescription>
          </CardHeader>
          <CardContent className="space-y-2">
            {sigData.signatures.map((sig) => {
              const isOpen = expandedSig === sig.contextId;
              return (
                <div
                  key={sig.contextId}
                  className="rounded-lg border border-slate-200 dark:border-slate-800"
                >
                  <button
                    type="button"
                    onClick={() => setExpandedSig(isOpen ? null : sig.contextId)}
                    className="flex w-full items-center justify-between gap-3 px-4 py-3 text-left hover:bg-slate-50 dark:hover:bg-slate-900/60"
                  >
                    <div className="flex flex-wrap items-center gap-2">
                      {isOpen ? <ChevronDown className="h-4 w-4 text-slate-500" /> : <ChevronRight className="h-4 w-4 text-slate-500" />}
                      <span className="font-mono text-xs font-semibold text-slate-900 dark:text-slate-100">
                        {sig.contextId}
                      </span>
                      {sig.payload && (
                        <>
                          <ResolutionStatusBadge status={sig.payload.beforeStatus} />
                          <span className="text-xs text-slate-400">→</span>
                          <ResolutionStatusBadge status={sig.payload.afterStatus} />
                        </>
                      )}
                    </div>
                    <span className="font-mono text-xs text-slate-500" title={sig.signatureHash}>
                      {shortHash(sig.signatureHash, 20)}
                    </span>
                  </button>

                  {isOpen && (
                    <div className="space-y-3 border-t border-slate-100 px-4 py-4 text-xs dark:border-slate-800">
                      <div>
                        <p className="font-semibold text-slate-700 dark:text-slate-300">SHA-256 Signature Hash</p>
                        <p className="mt-0.5 break-all font-mono text-slate-600 dark:text-slate-400">{sig.signatureHash}</p>
                      </div>
                      {sig.equivalenceScope && (
                        <div>
                          <p className="font-semibold text-slate-700 dark:text-slate-300">Equivalence Scope</p>
                          <p className="mt-0.5 text-slate-600 dark:text-slate-400">{sig.equivalenceScope}</p>
                        </div>
                      )}
                      {sig.payload && (
                        <div className="grid grid-cols-1 gap-3 sm:grid-cols-2 lg:grid-cols-3">
                          <PayloadList title="Added Dependencies" items={sig.payload.addedDependencies} />
                          <PayloadList title="Removed Dependencies" items={sig.payload.removedDependencies} />
                          <PayloadList title="Version Changes" items={sig.payload.versionChanges} />
                          <PayloadList title="Relationship Changes" items={sig.payload.relationshipChanges} />
                          <PayloadList title="Added Conflicts" items={sig.payload.addedConflicts} />
                          <PayloadList title="Removed Conflicts" items={sig.payload.removedConflicts} />
                          <PayloadList title="Unresolved Before" items={sig.payload.unresolvedBefore} />
                          <PayloadList title="Unresolved After" items={sig.payload.unresolvedAfter} />
                        </div>
                      )}
                    </div>
                  )}
                </div>
              );
            })}
          </CardContent>
        </Card>
      )}
    </AppShell>
  );
}

function Metric({ label, value, tip }: { label: string; value: string; tip?: string }) {
  return (
    <Card>
      <CardContent className="py-4">
        <p className="flex items-center gap-1 text-xs text-slate-500 dark:text-slate-400">
          <span>{label}</span>
          {tip && <InfoTip label={label} content={tip} />}
        </p>
        <p className="mt-1 text-xl font-bold tabular-nums text-slate-900 dark:text-slate-100">{value}</p>
      </CardContent>
    </Card>
  );
}

function PayloadList({ title, items }: { title: string; items: string[] }) {
  return (
    <div className="rounded-lg bg-slate-50 p-3 dark:bg-slate-900">
      <p className="font-semibold text-slate-700 dark:text-slate-300">
        {title} ({items.length})
      </p>
      {items.length === 0 ? (
        <p className="mt-1 text-slate-400">None</p>
      ) : (
        <ul className="mt-1 space-y-0.5 font-mono text-[11px] text-slate-600 dark:text-slate-400">
          {items.map((item, idx) => (
            <li key={idx} className="break-all">{item}</li>
          ))}
        </ul>
      )}
    </div>
  );
}
