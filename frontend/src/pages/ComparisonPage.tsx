import { useEffect, useMemo, useState } from 'react';
import { Link, useParams } from 'react-router-dom';
import { ArrowUpDown, ChevronDown, ChevronRight, GitCompare } from 'lucide-react';
import { AppShell } from '../components/layout/AppShell';
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '../components/ui/Card';
import { Button } from '../components/ui/Button';
import { Badge, type BadgeVariant } from '../components/ui/Badge';
import { Alert } from '../components/ui/Alert';
import { EmptyState, ErrorState, PageSkeleton } from '../components/ui/Feedback';
import { Pagination } from '../components/ui/Pagination';
import { InfoTip } from '../components/ui/Tooltip';
import { ResolutionStatusBadge } from '../components/status/StatusBadge';
import { DependencyGraphView } from '../components/graph/DependencyGraphView';
import { useAnalysisReport, useComparison } from '../api/queries';
import { useSession } from '../context/SessionContext';
import type { ContextComparisonDto, DependencyNodeInfo } from '../types/api';

type ChangeCategory =
  | 'all'
  | 'added'
  | 'removed'
  | 'upgraded'
  | 'downgraded'
  | 'other'
  | 'unchanged'
  | 'relationship'
  | 'conflict'
  | 'resolvedConflict'
  | 'unresolvedBefore'
  | 'unresolvedAfter';

interface ComparisonRow {
  id: string;
  category: Exclude<ChangeCategory, 'all'>;
  categoryLabel: string;
  badgeVariant: BadgeVariant;
  coordinate: string;
  changeDetail: string;
  details: Record<string, string>;
}

function nodeKey(n: DependencyNodeInfo): string {
  return n.classifier
    ? `${n.groupId}:${n.artifactId}:${n.type}:${n.classifier}`
    : `${n.groupId}:${n.artifactId}:${n.type}`;
}

function buildRows(cmp: ContextComparisonDto): ComparisonRow[] {
  const rows: ComparisonRow[] = [];

  cmp.addedDependencies.forEach((n, idx) =>
    rows.push({
      id: `added-${n.nodeId}-${idx}`,
      category: 'added',
      categoryLabel: 'Added',
      badgeVariant: 'success',
      coordinate: `${n.groupId}:${n.artifactId}`,
      changeDetail: `${n.version ?? '—'} (${n.scope})`,
      details: {
        Type: n.type,
        Classifier: n.classifier || '—',
        Direct: n.direct ? 'Yes' : 'No',
        Depth: String(n.minDepth),
        Optional: n.optional ? 'Yes' : 'No',
        Resolved: n.resolved ? 'Yes' : 'No',
        Paths: n.paths.map((p) => p.join(' → ')).join('\n') || '—',
      },
    }),
  );

  cmp.removedDependencies.forEach((n, idx) =>
    rows.push({
      id: `removed-${n.nodeId}-${idx}`,
      category: 'removed',
      categoryLabel: 'Removed',
      badgeVariant: 'danger',
      coordinate: `${n.groupId}:${n.artifactId}`,
      changeDetail: `${n.version ?? '—'} (${n.scope})`,
      details: {
        Type: n.type,
        Classifier: n.classifier || '—',
        Direct: n.direct ? 'Yes' : 'No',
        Depth: String(n.minDepth),
        Paths: n.paths.map((p) => p.join(' → ')).join('\n') || '—',
      },
    }),
  );

  cmp.upgradedDependencies.forEach((v, idx) =>
    rows.push({
      id: `upgraded-${v.artifactKey}-${idx}`,
      category: 'upgraded',
      categoryLabel: 'Upgraded',
      badgeVariant: 'info',
      coordinate: `${v.groupId}:${v.artifactId}`,
      changeDetail: `${v.beforeVersion ?? '—'} → ${v.afterVersion ?? '—'}`,
      details: {
        'Artifact Key': v.artifactKey,
        'Scope Change': `${v.beforeScope ?? '—'} → ${v.afterScope ?? '—'}`,
        'Direct Change': `${v.beforeDirect ? 'direct' : 'transitive'} → ${v.afterDirect ? 'direct' : 'transitive'}`,
        'Before Paths': v.beforePaths.map((p) => p.join(' → ')).join('\n') || '—',
        'After Paths': v.afterPaths.map((p) => p.join(' → ')).join('\n') || '—',
      },
    }),
  );

  cmp.downgradedDependencies.forEach((v, idx) =>
    rows.push({
      id: `downgraded-${v.artifactKey}-${idx}`,
      category: 'downgraded',
      categoryLabel: 'Downgraded',
      badgeVariant: 'warning',
      coordinate: `${v.groupId}:${v.artifactId}`,
      changeDetail: `${v.beforeVersion ?? '—'} → ${v.afterVersion ?? '—'}`,
      details: {
        'Artifact Key': v.artifactKey,
        'Scope Change': `${v.beforeScope ?? '—'} → ${v.afterScope ?? '—'}`,
        'Direct Change': `${v.beforeDirect ? 'direct' : 'transitive'} → ${v.afterDirect ? 'direct' : 'transitive'}`,
        'Before Paths': v.beforePaths.map((p) => p.join(' → ')).join('\n') || '—',
        'After Paths': v.afterPaths.map((p) => p.join(' → ')).join('\n') || '—',
      },
    }),
  );

  cmp.otherVersionOrScopeChanges.forEach((v, idx) =>
    rows.push({
      id: `other-${v.artifactKey}-${idx}`,
      category: 'other',
      categoryLabel: 'Version/Scope Change',
      badgeVariant: 'purple',
      coordinate: `${v.groupId}:${v.artifactId}`,
      changeDetail: `${v.beforeVersion ?? '—'} (${v.beforeScope ?? '—'}) → ${v.afterVersion ?? '—'} (${v.afterScope ?? '—'})`,
      details: {
        'Artifact Key': v.artifactKey,
        'Before Paths': v.beforePaths.map((p) => p.join(' → ')).join('\n') || '—',
        'After Paths': v.afterPaths.map((p) => p.join(' → ')).join('\n') || '—',
      },
    }),
  );

  cmp.relationshipChanges.forEach((rc, idx) =>
    rows.push({
      id: `rel-${rc.artifactKey}-${idx}`,
      category: 'relationship',
      categoryLabel: `Relationship (${rc.changeType})`,
      badgeVariant: 'purple',
      coordinate: rc.artifactKey,
      changeDetail: rc.detail ?? rc.changeType,
      details: {
        'Change Type': rc.changeType,
        'Before Path': rc.beforePath ?? '—',
        'After Path': rc.afterPath ?? '—',
      },
    }),
  );

  cmp.potentialConflicts.forEach((c, idx) =>
    rows.push({
      id: `conflict-${c.artifactKey}-${idx}`,
      category: 'conflict',
      categoryLabel: 'Potential Conflict',
      badgeVariant: 'warning',
      coordinate: c.artifactKey,
      changeDetail: `Selected ${c.selectedVersion ?? '?'} vs omitted ${c.omittedVersion ?? '?'}`,
      details: {
        'Winner Path': c.winnerPath ?? '—',
        'Omitted Path': c.omittedPath ?? '—',
        Reason: c.reason ?? '—',
      },
    }),
  );

  cmp.resolvedConflicts.forEach((c, idx) =>
    rows.push({
      id: `resolved-conflict-${c.artifactKey}-${idx}`,
      category: 'resolvedConflict',
      categoryLabel: 'Resolved Conflict',
      badgeVariant: 'success',
      coordinate: c.artifactKey,
      changeDetail: `Previously omitted ${c.omittedVersion ?? '?'} (selected ${c.selectedVersion ?? '?'})`,
      details: {
        'Winner Path': c.winnerPath ?? '—',
        'Omitted Path': c.omittedPath ?? '—',
        Reason: c.reason ?? '—',
      },
    }),
  );

  cmp.beforeUnresolvedArtifacts.forEach((u, idx) =>
    rows.push({
      id: `unres-before-${u.coordinate}-${idx}`,
      category: 'unresolvedBefore',
      categoryLabel: 'Unresolved (Before)',
      badgeVariant: 'danger',
      coordinate: u.coordinate,
      changeDetail: u.reason ?? 'Unresolved before upgrade',
      details: { Repository: u.repositoryInfo ?? '—' },
    }),
  );

  cmp.afterUnresolvedArtifacts.forEach((u, idx) =>
    rows.push({
      id: `unres-after-${u.coordinate}-${idx}`,
      category: 'unresolvedAfter',
      categoryLabel: 'Unresolved (After)',
      badgeVariant: 'danger',
      coordinate: u.coordinate,
      changeDetail: u.reason ?? 'Unresolved after upgrade',
      details: { Repository: u.repositoryInfo ?? '—' },
    }),
  );

  cmp.unchangedDependencyCoordinates.forEach((coord, idx) =>
    rows.push({
      id: `unchanged-${coord}-${idx}`,
      category: 'unchanged',
      categoryLabel: 'Unchanged',
      badgeVariant: 'neutral',
      coordinate: coord,
      changeDetail: 'No coordinate or version change detected',
      details: {},
    }),
  );

  return rows;
}

export function ComparisonPage() {
  const { analysisId: routeAnalysisId } = useParams<{ analysisId: string }>();
  const { activeAnalysisId, setActiveAnalysisId } = useSession();
  const analysisId = routeAnalysisId ?? activeAnalysisId ?? undefined;

  useEffect(() => {
    if (routeAnalysisId && routeAnalysisId !== activeAnalysisId) {
      setActiveAnalysisId(routeAnalysisId);
    }
  }, [routeAnalysisId, activeAnalysisId, setActiveAnalysisId]);

  const comparisonQuery = useComparison(analysisId);
  const reportQuery = useAnalysisReport(analysisId);

  const [selectedContextId, setSelectedContextId] = useState<string | null>(null);
  const [category, setCategory] = useState<ChangeCategory>('all');
  const [search, setSearch] = useState('');
  const [sortAsc, setSortAsc] = useState(true);
  const [expandedRowId, setExpandedRowId] = useState<string | null>(null);
  const [page, setPage] = useState(1);
  const PAGE_SIZE = 30;

  useEffect(() => {
    setPage(1);
  }, [selectedContextId, category, search, sortAsc]);

  const comparisons = comparisonQuery.data?.comparisons ?? [];
  useEffect(() => {
    if (!selectedContextId && comparisons.length > 0) {
      setSelectedContextId(comparisons[0].contextId);
    }
  }, [selectedContextId, comparisons]);

  const activeComparison =
    comparisons.find((c) => c.contextId === selectedContextId) ?? comparisons[0];

  const allRows = useMemo(
    () => (activeComparison ? buildRows(activeComparison) : []),
    [activeComparison],
  );

  const filteredRows = useMemo(() => {
    const q = search.trim().toLowerCase();
    const list = allRows.filter((row) => {
      if (category !== 'all' && row.category !== category) return false;
      if (!q) return true;
      return (
        row.coordinate.toLowerCase().includes(q) ||
        row.changeDetail.toLowerCase().includes(q) ||
        row.categoryLabel.toLowerCase().includes(q)
      );
    });
    return [...list].sort((a, b) =>
      sortAsc
        ? a.coordinate.localeCompare(b.coordinate)
        : b.coordinate.localeCompare(a.coordinate),
    );
  }, [allRows, category, search, sortAsc]);

  const paginatedRows = useMemo(
    () => filteredRows.slice((page - 1) * PAGE_SIZE, page * PAGE_SIZE),
    [filteredRows, page],
  );

  if (!analysisId) {
    return (
      <AppShell
        title="Dependency Comparison"
        description="Inspect before/after dependency differences, relationship changes, conflicts, and unresolved artifacts."
        breadcrumbs={[{ label: 'Dashboard', to: '/' }, { label: 'Dependency Comparison' }]}
      >
        <EmptyState
          icon={<GitCompare className="h-6 w-6" />}
          title="No analysis selected"
          description="Run an upgrade analysis to inspect before-and-after dependency comparisons."
          action={
            <Link to="/connect">
              <Button>Connect Repository</Button>
            </Link>
          }
        />
      </AppShell>
    );
  }

  const beforeGraph = reportQuery.data?.dependencyGraphs.beforeGraphs.find(
    (g) => g.contextId === activeComparison?.contextId,
  );
  const afterGraph = reportQuery.data?.dependencyGraphs.afterGraphs.find(
    (g) => g.contextId === activeComparison?.contextId,
  );

  const addedKeys = new Set(activeComparison?.addedDependencies.map(nodeKey) ?? []);
  const removedKeys = new Set(activeComparison?.removedDependencies.map(nodeKey) ?? []);
  const modifiedKeys = new Set([
    ...(activeComparison?.upgradedDependencies.map((v) => v.artifactKey) ?? []),
    ...(activeComparison?.downgradedDependencies.map((v) => v.artifactKey) ?? []),
    ...(activeComparison?.otherVersionOrScopeChanges.map((v) => v.artifactKey) ?? []),
  ]);
  const conflictKeys = new Set(activeComparison?.potentialConflicts.map((c) => c.artifactKey) ?? []);

  return (
    <AppShell
      title="Dependency Comparison"
      description={
        comparisonQuery.data
          ? `${comparisonQuery.data.proposal.groupId}:${comparisonQuery.data.proposal.artifactId} (${comparisonQuery.data.proposal.currentVersion ?? '?'} → ${comparisonQuery.data.proposal.proposedVersion})`
          : `Analysis ${analysisId}`
      }
      breadcrumbs={[
        { label: 'Dashboard', to: '/' },
        { label: 'Analysis', to: `/analysis/${encodeURIComponent(analysisId)}` },
        { label: 'Comparison' },
      ]}
    >
      {comparisonQuery.isLoading && <PageSkeleton />}
      {comparisonQuery.isError && (
        <ErrorState
          title="Failed to load dependency comparison"
          error={comparisonQuery.error}
          onRetry={() => comparisonQuery.refetch()}
        />
      )}

      {activeComparison && (
        <div className="space-y-6">
          <div className="flex flex-wrap gap-2">
            {comparisons.map((cmp) => (
              <button
                key={cmp.contextId}
                type="button"
                onClick={() => {
                  setSelectedContextId(cmp.contextId);
                  setExpandedRowId(null);
                }}
                className={`inline-flex items-center gap-2 rounded-lg border px-3 py-2 text-xs font-medium transition-colors ${
                  activeComparison.contextId === cmp.contextId
                    ? 'border-indigo-500 bg-indigo-50 text-indigo-800 dark:border-indigo-400 dark:bg-indigo-950/60 dark:text-indigo-200'
                    : 'border-slate-200 bg-white text-slate-700 hover:bg-slate-50 dark:border-slate-800 dark:bg-slate-900 dark:text-slate-300'
                }`}
              >
                <span className="font-mono">{cmp.contextId}</span>
                <ResolutionStatusBadge status={cmp.afterStatus} />
              </button>
            ))}
          </div>

          {activeComparison.hasResolutionFailures && (
            <Alert variant="danger" title="Resolution Failures in This Context">
              {activeComparison.failureSummary ?? 'Before or after resolution did not succeed completely.'}
            </Alert>
          )}

          <div className="grid grid-cols-2 gap-3 sm:grid-cols-3 lg:grid-cols-6">
            <CountCard label="Added" count={activeComparison.addedDependencies.length} />
            <CountCard label="Removed" count={activeComparison.removedDependencies.length} />
            <CountCard label="Upgraded" count={activeComparison.upgradedDependencies.length} />
            <CountCard label="Downgraded" count={activeComparison.downgradedDependencies.length} />
            <CountCard
              label="Potential Conflicts"
              count={activeComparison.potentialConflicts.length}
              tip="Multiple versions requested for the same artifact; distinct from normal version upgrades."
            />
            <CountCard label="Unchanged" count={activeComparison.unchangedDependencyCoordinates.length} />
          </div>

          <Card>
            <CardHeader>
              <CardTitle>Detailed Comparison Table</CardTitle>
              <CardDescription>
                Context <code className="font-mono text-xs">{activeComparison.contextId}</code> •
                Before: {activeComparison.beforeStatus} • After: {activeComparison.afterStatus}
              </CardDescription>
            </CardHeader>
            <CardContent className="space-y-4">
              <div className="flex flex-col gap-3 sm:flex-row sm:items-center">
                <input
                  type="search"
                  value={search}
                  onChange={(e) => setSearch(e.target.value)}
                  placeholder="Search coordinate, version, or detail…"
                  aria-label="Search comparison entries"
                  className="block w-full max-w-sm rounded-lg border border-slate-300 bg-white px-3 py-1.5 text-sm text-slate-900 focus:border-indigo-500 focus:outline-none focus:ring-2 focus:ring-indigo-500/20 dark:border-slate-700 dark:bg-slate-950 dark:text-slate-100"
                />

                <select
                  value={category}
                  onChange={(e) => setCategory(e.target.value as ChangeCategory)}
                  aria-label="Filter by change category"
                  className="rounded-lg border border-slate-300 bg-white px-3 py-1.5 text-sm text-slate-900 focus:border-indigo-500 focus:outline-none focus:ring-2 focus:ring-indigo-500/20 dark:border-slate-700 dark:bg-slate-950 dark:text-slate-100"
                >
                  <option value="all">All categories ({allRows.length})</option>
                  <option value="added">Added ({activeComparison.addedDependencies.length})</option>
                  <option value="removed">Removed ({activeComparison.removedDependencies.length})</option>
                  <option value="upgraded">Upgraded ({activeComparison.upgradedDependencies.length})</option>
                  <option value="downgraded">Downgraded ({activeComparison.downgradedDependencies.length})</option>
                  <option value="other">Other version/scope ({activeComparison.otherVersionOrScopeChanges.length})</option>
                  <option value="relationship">Relationship changes ({activeComparison.relationshipChanges.length})</option>
                  <option value="conflict">Potential conflicts ({activeComparison.potentialConflicts.length})</option>
                  <option value="resolvedConflict">Resolved conflicts ({activeComparison.resolvedConflicts.length})</option>
                  <option value="unresolvedBefore">Unresolved before ({activeComparison.beforeUnresolvedArtifacts.length})</option>
                  <option value="unresolvedAfter">Unresolved after ({activeComparison.afterUnresolvedArtifacts.length})</option>
                  <option value="unchanged">Unchanged ({activeComparison.unchangedDependencyCoordinates.length})</option>
                </select>

                <Button
                  variant="outline"
                  size="sm"
                  onClick={() => setSortAsc((prev) => !prev)}
                  icon={<ArrowUpDown className="h-3.5 w-3.5" />}
                >
                  Sort {sortAsc ? 'A → Z' : 'Z → A'}
                </Button>
              </div>

              <div className="overflow-x-auto rounded-lg border border-slate-200 dark:border-slate-800">
                <table className="min-w-full divide-y divide-slate-200 text-sm dark:divide-slate-800">
                  <thead className="bg-slate-50 text-left text-xs font-semibold uppercase tracking-wide text-slate-500 dark:bg-slate-900 dark:text-slate-400">
                    <tr>
                      <th className="w-8 px-3 py-2.5" />
                      <th className="px-3 py-2.5">Category</th>
                      <th className="px-3 py-2.5">Coordinate</th>
                      <th className="px-3 py-2.5">Detail</th>
                    </tr>
                  </thead>
                  <tbody className="divide-y divide-slate-100 dark:divide-slate-800">
                    {paginatedRows.map((row) => {
                      const hasDetails = Object.keys(row.details).length > 0;
                      const expanded = expandedRowId === row.id;
                      return (
                        <tr key={row.id} className="align-top">
                          <td className="px-3 py-2.5">
                            {hasDetails && (
                              <button
                                type="button"
                                aria-label={expanded ? `Collapse ${row.coordinate}` : `Expand ${row.coordinate}`}
                                onClick={() => setExpandedRowId(expanded ? null : row.id)}
                                className="rounded p-0.5 text-slate-500 hover:bg-slate-100 dark:hover:bg-slate-800"
                              >
                                {expanded ? <ChevronDown className="h-4 w-4" /> : <ChevronRight className="h-4 w-4" />}
                              </button>
                            )}
                          </td>
                          <td className="px-3 py-2.5 whitespace-nowrap">
                            <Badge variant={row.badgeVariant}>{row.categoryLabel}</Badge>
                          </td>
                          <td className="px-3 py-2.5 font-mono text-xs text-slate-900 dark:text-slate-100">
                            {row.coordinate}
                            {expanded && hasDetails && (
                              <dl className="mt-3 space-y-1.5 rounded-lg bg-slate-50 p-3 font-sans text-xs dark:bg-slate-900">
                                {Object.entries(row.details).map(([k, v]) => (
                                  <div key={k} className="grid grid-cols-1 gap-1 sm:grid-cols-[140px_1fr]">
                                    <dt className="font-semibold text-slate-600 dark:text-slate-400">{k}</dt>
                                    <dd className="whitespace-pre-wrap break-all font-mono text-slate-800 dark:text-slate-200">
                                      {v}
                                    </dd>
                                  </div>
                                ))}
                              </dl>
                            )}
                          </td>
                          <td className="px-3 py-2.5 font-mono text-xs text-slate-700 dark:text-slate-300">
                            {row.changeDetail}
                          </td>
                        </tr>
                      );
                    })}
                    {filteredRows.length === 0 && (
                      <tr>
                        <td colSpan={4} className="px-3 py-8 text-center text-sm text-slate-500">
                          No comparison entries match the selected filter.
                        </td>
                      </tr>
                    )}
                  </tbody>
                </table>
              </div>
              <Pagination
                page={page}
                pageSize={PAGE_SIZE}
                totalItems={filteredRows.length}
                onPageChange={setPage}
              />
            </CardContent>
          </Card>

          {(beforeGraph || afterGraph) && (
            <div className="grid grid-cols-1 gap-6 xl:grid-cols-2">
              <Card>
                <CardHeader>
                  <CardTitle>Before Upgrade Graph</CardTitle>
                  <CardDescription>Context {activeComparison.contextId}</CardDescription>
                </CardHeader>
                <CardContent className="space-y-4">
                  {beforeGraph && beforeGraph.moduleGraphs.length > 0 ? (
                    beforeGraph.moduleGraphs.map((mg) => (
                      <DependencyGraphView
                        key={`before-${mg.sourceFile}`}
                        graph={mg}
                        removedKeys={removedKeys}
                        modifiedKeys={modifiedKeys}
                        conflictKeys={conflictKeys}
                        heightClass="h-[440px]"
                      />
                    ))
                  ) : (
                    <EmptyState
                      title="Before graph unavailable"
                      description="No before-upgrade module graphs were returned for this context."
                    />
                  )}
                </CardContent>
              </Card>

              <Card>
                <CardHeader>
                  <CardTitle>After Upgrade Graph</CardTitle>
                  <CardDescription>Context {activeComparison.contextId}</CardDescription>
                </CardHeader>
                <CardContent className="space-y-4">
                  {afterGraph && afterGraph.moduleGraphs.length > 0 ? (
                    afterGraph.moduleGraphs.map((mg) => (
                      <DependencyGraphView
                        key={`after-${mg.sourceFile}`}
                        graph={mg}
                        addedKeys={addedKeys}
                        modifiedKeys={modifiedKeys}
                        conflictKeys={conflictKeys}
                        heightClass="h-[440px]"
                      />
                    ))
                  ) : (
                    <EmptyState
                      title="After graph unavailable"
                      description="No after-upgrade module graphs were returned for this context."
                    />
                  )}
                </CardContent>
              </Card>
            </div>
          )}
        </div>
      )}
    </AppShell>
  );
}

function CountCard({ label, count, tip }: { label: string; count: number; tip?: string }) {
  return (
    <Card>
      <CardContent className="py-3.5">
        <p className="flex items-center gap-1 text-xs text-slate-500 dark:text-slate-400">
          <span>{label}</span>
          {tip && <InfoTip label={label} content={tip} />}
        </p>
        <p className="mt-1 text-xl font-bold tabular-nums text-slate-900 dark:text-slate-100">{count}</p>
      </CardContent>
    </Card>
  );
}
