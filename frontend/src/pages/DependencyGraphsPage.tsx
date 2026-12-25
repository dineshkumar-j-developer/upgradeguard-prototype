import { useEffect, useState } from 'react';
import { Link, useParams } from 'react-router-dom';
import { ArrowRight, Network, Play, RefreshCw } from 'lucide-react';
import { AppShell } from '../components/layout/AppShell';
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '../components/ui/Card';
import { Button } from '../components/ui/Button';
import { Badge } from '../components/ui/Badge';
import { Alert } from '../components/ui/Alert';
import { EmptyState, ErrorState, PageSkeleton, ProcessingNotice } from '../components/ui/Feedback';
import { DiagnosticsList } from '../components/ui/DiagnosticsList';
import { ResolutionStatusBadge } from '../components/status/StatusBadge';
import { DependencyGraphView } from '../components/graph/DependencyGraphView';
import { ApiError } from '../api/client';
import { useProjectContexts, useProjectGraphs, useResolveGraphs } from '../api/queries';
import { useSession } from '../context/SessionContext';

export function DependencyGraphsPage() {
  const { projectId: routeProjectId } = useParams<{ projectId: string }>();
  const { activeProjectId, setActiveProjectId } = useSession();
  const projectId = routeProjectId ?? activeProjectId ?? undefined;

  useEffect(() => {
    if (routeProjectId && routeProjectId !== activeProjectId) {
      setActiveProjectId(routeProjectId);
    }
  }, [routeProjectId, activeProjectId, setActiveProjectId]);

  const contextsQuery = useProjectContexts(projectId);
  const graphsQuery = useProjectGraphs(projectId);
  const resolveMutation = useResolveGraphs(projectId ?? '');

  const [selectedContextIds, setSelectedContextIds] = useState<string[]>([]);
  const [mavenCentralEnabled, setMavenCentralEnabled] = useState(true);
  const [allowPomRepositories, setAllowPomRepositories] = useState(true);
  const [offline, setOffline] = useState(false);
  const [activeGraphContextId, setActiveGraphContextId] = useState<string | null>(null);

  const graphsData = graphsQuery.data;
  const availableContexts = contextsQuery.data?.contexts ?? [];

  useEffect(() => {
    if (!activeGraphContextId && graphsData?.graphs.length) {
      setActiveGraphContextId(graphsData.graphs[0].contextId);
    }
  }, [activeGraphContextId, graphsData]);

  if (!projectId) {
    return (
      <AppShell
        title="Dependency Graphs"
        description="Resolve context-specific effective Maven models and transitive dependency graphs."
        breadcrumbs={[{ label: 'Dashboard', to: '/' }, { label: 'Dependency Graphs' }]}
      >
        <EmptyState
          icon={<Network className="h-6 w-6" />}
          title="No project selected"
          description="Connect a repository and generate build contexts before resolving dependency graphs."
          action={
            <Link to="/connect">
              <Button>Connect Repository</Button>
            </Link>
          }
        />
      </AppShell>
    );
  }

  const toggleContextSelection = (contextId: string) => {
    setSelectedContextIds((prev) =>
      prev.includes(contextId) ? prev.filter((id) => id !== contextId) : [...prev, contextId],
    );
  };

  const handleResolve = async () => {
    const result = await resolveMutation.mutateAsync({
      contextIds: selectedContextIds.length > 0 ? selectedContextIds : undefined,
      mavenCentralEnabled,
      allowPomRepositories,
      offline,
    });
    if (result.graphs.length > 0) {
      setActiveGraphContextId(result.graphs[0].contextId);
    }
  };

  const isGraphsNotGenerated =
    graphsQuery.isError && graphsQuery.error instanceof ApiError && graphsQuery.error.status === 409;
  const isContextsMissing =
    contextsQuery.isError && contextsQuery.error instanceof ApiError && contextsQuery.error.status === 409;

  const activeGraph = graphsData?.graphs.find((g) => g.contextId === activeGraphContextId) ?? graphsData?.graphs[0];

  return (
    <AppShell
      title="Dependency Graphs"
      description="Resolve and inspect the effective dependency graph for each build context."
      breadcrumbs={[
        { label: 'Dashboard', to: '/' },
        { label: 'Build Contexts', to: `/projects/${encodeURIComponent(projectId)}/contexts` },
        { label: 'Dependency Graphs' },
      ]}
      actions={
        <>
          <Button
            variant="outline"
            size="sm"
            onClick={() => graphsQuery.refetch()}
            loading={graphsQuery.isFetching}
            icon={<RefreshCw className="h-3.5 w-3.5" />}
          >
            Refresh
          </Button>
          <Link to={`/projects/${encodeURIComponent(projectId)}/upgrade`}>
            <Button size="sm" icon={<ArrowRight className="h-3.5 w-3.5" />}>
              Run Upgrade Analysis
            </Button>
          </Link>
        </>
      }
    >
      <div className="space-y-6">
        {isContextsMissing && (
          <Alert variant="warning" title="Build Contexts Required">
            Generate build contexts first before resolving dependency graphs.{' '}
            <Link
              to={`/projects/${encodeURIComponent(projectId)}/contexts`}
              className="font-semibold underline"
            >
              Go to Build Contexts
            </Link>
          </Alert>
        )}

        <Card>
          <CardHeader>
            <CardTitle>Resolve Dependency Graphs</CardTitle>
            <CardDescription>
              Select build contexts or leave empty to resolve all contexts.
            </CardDescription>
          </CardHeader>
          <CardContent className="space-y-4">
            {availableContexts.length > 0 && (
              <div>
                <p className="mb-2 text-xs font-medium text-slate-700 dark:text-slate-300">
                  Target Contexts (optional filter)
                </p>
                <div className="flex flex-wrap gap-2">
                  {availableContexts.map((ctx) => {
                    const checked = selectedContextIds.includes(ctx.contextId);
                    return (
                      <label
                        key={ctx.contextId}
                        className="inline-flex cursor-pointer items-center gap-2 rounded-lg border border-slate-200 bg-slate-50 px-3 py-1.5 text-xs font-mono hover:bg-slate-100 dark:border-slate-700 dark:bg-slate-800/70 dark:hover:bg-slate-800"
                      >
                        <input
                          type="checkbox"
                          checked={checked}
                          onChange={() => toggleContextSelection(ctx.contextId)}
                          className="rounded border-slate-300 text-indigo-600 focus:ring-indigo-500"
                        />
                        {ctx.contextId}
                      </label>
                    );
                  })}
                </div>
              </div>
            )}

            <div className="flex flex-wrap gap-6 text-sm">
              <label className="inline-flex cursor-pointer items-center gap-2">
                <input
                  type="checkbox"
                  checked={mavenCentralEnabled}
                  onChange={(e) => setMavenCentralEnabled(e.target.checked)}
                  className="rounded border-slate-300 text-indigo-600 focus:ring-indigo-500"
                />
                Maven Central enabled
              </label>
              <label className="inline-flex cursor-pointer items-center gap-2">
                <input
                  type="checkbox"
                  checked={allowPomRepositories}
                  onChange={(e) => setAllowPomRepositories(e.target.checked)}
                  className="rounded border-slate-300 text-indigo-600 focus:ring-indigo-500"
                />
                Allow POM repositories
              </label>
              <label className="inline-flex cursor-pointer items-center gap-2">
                <input
                  type="checkbox"
                  checked={offline}
                  onChange={(e) => setOffline(e.target.checked)}
                  className="rounded border-slate-300 text-indigo-600 focus:ring-indigo-500"
                />
                Offline mode
              </label>
            </div>

            <div className="flex justify-end">
              <Button
                onClick={handleResolve}
                loading={resolveMutation.isPending}
                icon={<Play className="h-4 w-4" />}
              >
                {resolveMutation.isPending ? 'Resolving Graphs…' : 'Generate Graphs'}
              </Button>
            </div>
          </CardContent>
        </Card>

        {resolveMutation.isPending && (
          <ProcessingNotice
            title="Resolving dependency graphs…"
            detail="Building effective Maven models and resolving transitive dependencies per context."
          />
        )}

        {graphsQuery.isLoading && <PageSkeleton />}

        {resolveMutation.isError && (
          <ErrorState title="Dependency graph resolution failed" error={resolveMutation.error} />
        )}

        {graphsQuery.isError && !isGraphsNotGenerated && (
          <ErrorState
            title="Could not retrieve dependency graphs"
            error={graphsQuery.error}
            onRetry={() => graphsQuery.refetch()}
          />
        )}

        {isGraphsNotGenerated && !resolveMutation.isPending && (
          <EmptyState
            icon={<Network className="h-6 w-6" />}
            title="No dependency graphs resolved yet"
            description="Click 'Generate Graphs' above to resolve effective models and transitive dependency graphs for your contexts."
          />
        )}

        {graphsData && graphsData.graphs.length > 0 && (
          <div className="space-y-4">
            <div className="flex flex-wrap gap-2">
              {graphsData.graphs.map((g) => (
                <button
                  key={g.contextId}
                  type="button"
                  onClick={() => setActiveGraphContextId(g.contextId)}
                  className={`inline-flex items-center gap-2 rounded-lg border px-3 py-2 text-xs font-medium transition-colors ${
                    activeGraph?.contextId === g.contextId
                      ? 'border-indigo-500 bg-indigo-50 text-indigo-800 dark:border-indigo-400 dark:bg-indigo-950/60 dark:text-indigo-200'
                      : 'border-slate-200 bg-white text-slate-700 hover:bg-slate-50 dark:border-slate-800 dark:bg-slate-900 dark:text-slate-300'
                  }`}
                >
                  <span className="font-mono">{g.contextId}</span>
                  <ResolutionStatusBadge status={g.status} />
                </button>
              ))}
            </div>

            {activeGraph && (
              <Card>
                <CardHeader>
                  <div className="flex flex-wrap items-center gap-2">
                    <CardTitle className="font-mono">{activeGraph.contextId}</CardTitle>
                    <ResolutionStatusBadge status={activeGraph.status} />
                    {activeGraph.effectiveModelStatus && (
                      <Badge variant="neutral">Model: {activeGraph.effectiveModelStatus}</Badge>
                    )}
                  </div>
                  <CardDescription>
                    Active profiles:{' '}
                    {activeGraph.activeProfileIds.length > 0
                      ? activeGraph.activeProfileIds.join(', ')
                      : 'None'}
                  </CardDescription>
                </CardHeader>
                <CardContent className="space-y-6">
                  {activeGraph.failureReason && (
                    <Alert variant="danger" title="Resolution Failure">
                      {activeGraph.failureReason}
                    </Alert>
                  )}

                  {activeGraph.moduleGraphs.length === 0 ? (
                    <EmptyState
                      icon={<Network className="h-6 w-6" />}
                      title="No module graphs returned"
                      description="This context returned no module dependency graphs."
                    />
                  ) : (
                    activeGraph.moduleGraphs.map((mg) => (
                      <DependencyGraphView key={mg.sourceFile} graph={mg} />
                    ))
                  )}

                  {activeGraph.diagnostics.length > 0 && (
                    <div className="space-y-2">
                      <h4 className="text-sm font-semibold text-slate-900 dark:text-slate-100">
                        Context Diagnostics
                      </h4>
                      <DiagnosticsList diagnostics={activeGraph.diagnostics} />
                    </div>
                  )}
                </CardContent>
              </Card>
            )}
          </div>
        )}
      </div>
    </AppShell>
  );
}
