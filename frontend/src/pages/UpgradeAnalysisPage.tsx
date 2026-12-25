import { useEffect } from 'react';
import { Link, useNavigate, useParams } from 'react-router-dom';
import { useForm } from 'react-hook-form';
import { zodResolver } from '@hookform/resolvers/zod';
import { ArrowUpCircle } from 'lucide-react';
import { AppShell } from '../components/layout/AppShell';
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '../components/ui/Card';
import { Button } from '../components/ui/Button';
import { Input } from '../components/ui/Field';
import { Alert } from '../components/ui/Alert';
import { EmptyState, ErrorState, ProcessingNotice } from '../components/ui/Feedback';
import { ApiError } from '../api/client';
import { useProjectContexts, useProjectDiscovery, useRunUpgradeAnalysis } from '../api/queries';
import { useSession } from '../context/SessionContext';
import { upgradeProposalSchema, type UpgradeProposalFormValues } from '../utils/validation';

export function UpgradeAnalysisPage() {
  const { projectId: routeProjectId } = useParams<{ projectId: string }>();
  const navigate = useNavigate();
  const { activeProjectId, setActiveProjectId, recordAnalysis } = useSession();
  const projectId = routeProjectId ?? activeProjectId ?? undefined;

  useEffect(() => {
    if (routeProjectId && routeProjectId !== activeProjectId) {
      setActiveProjectId(routeProjectId);
    }
  }, [routeProjectId, activeProjectId, setActiveProjectId]);

  const discoveryQuery = useProjectDiscovery(projectId);
  const contextsQuery = useProjectContexts(projectId);
  const runMutation = useRunUpgradeAnalysis(projectId ?? '');

  const form = useForm<UpgradeProposalFormValues>({
    resolver: zodResolver(upgradeProposalSchema),
    defaultValues: {
      groupId: '',
      artifactId: '',
      currentVersion: '',
      proposedVersion: '',
      type: 'jar',
      classifier: '',
      contextIds: [],
      mavenCentralEnabled: true,
      allowPomRepositories: true,
      offline: false,
    },
  });

  if (!projectId) {
    return (
      <AppShell
        title="Upgrade Analysis"
        description="Submit a Maven dependency upgrade proposal to run before/after graph analysis."
        breadcrumbs={[{ label: 'Dashboard', to: '/' }, { label: 'Upgrade Analysis' }]}
      >
        <EmptyState
          icon={<ArrowUpCircle className="h-6 w-6" />}
          title="No project selected"
          description="Connect a GitHub repository and generate build contexts before proposing an upgrade."
          action={
            <Link to="/connect">
              <Button>Connect Repository</Button>
            </Link>
          }
        />
      </AppShell>
    );
  }

  const contexts = contextsQuery.data?.contexts ?? [];
  const isContextsMissing =
    contextsQuery.isError && contextsQuery.error instanceof ApiError && contextsQuery.error.status === 409;
  const knownDependencies = discoveryQuery.data?.directDependencies ?? [];
  const selectedContextIds = form.watch('contextIds');

  const toggleContextId = (contextId: string) => {
    const current = form.getValues('contextIds');
    const next = current.includes(contextId)
      ? current.filter((id) => id !== contextId)
      : [...current, contextId];
    form.setValue('contextIds', next);
  };

  const prefillDependency = (groupId: string, artifactId: string, version: string | null) => {
    form.setValue('groupId', groupId, { shouldValidate: true });
    form.setValue('artifactId', artifactId, { shouldValidate: true });
    form.setValue('currentVersion', version ?? '');
  };

  const onSubmit = async (values: UpgradeProposalFormValues) => {
    const envelope = await runMutation.mutateAsync({
      groupId: values.groupId.trim(),
      artifactId: values.artifactId.trim(),
      currentVersion: values.currentVersion?.trim() || undefined,
      proposedVersion: values.proposedVersion.trim(),
      type: values.type?.trim() || 'jar',
      classifier: values.classifier?.trim() || '',
      contextIds: values.contextIds.length > 0 ? values.contextIds : [],
      mavenCentralEnabled: values.mavenCentralEnabled,
      allowPomRepositories: values.allowPomRepositories,
      offline: values.offline,
    });
    recordAnalysis(envelope.data);
    navigate(`/analysis/${encodeURIComponent(envelope.data.analysisId)}`);
  };

  return (
    <AppShell
      title="Upgrade Analysis"
      description="Analyze the impact of a proposed dependency upgrade."
      breadcrumbs={[
        { label: 'Dashboard', to: '/' },
        { label: 'Discovery', to: `/projects/${encodeURIComponent(projectId)}/discovery` },
        { label: 'Upgrade Analysis' },
      ]}
    >
      <div className="mx-auto max-w-4xl space-y-5">
        {isContextsMissing && (
          <Alert variant="warning" title="Build Contexts Required">
            Generate build contexts before running upgrade analysis.{' '}
            <Link
              to={`/projects/${encodeURIComponent(projectId)}/contexts`}
              className="font-semibold underline"
            >
              Configure Build Contexts
            </Link>
          </Alert>
        )}

        <Card>
          <CardHeader>
            <CardTitle>Upgrade Proposal</CardTitle>
            <CardDescription>
              Specify the dependency coordinate and target version to evaluate.
            </CardDescription>
          </CardHeader>
          <CardContent>
            <form onSubmit={form.handleSubmit(onSubmit)} noValidate className="space-y-5">
              <div className="grid grid-cols-1 gap-4 sm:grid-cols-2">
                <Input
                  label="groupId"
                  required
                  placeholder="e.g. com.fasterxml.jackson.core"
                  error={form.formState.errors.groupId?.message}
                  {...form.register('groupId')}
                />
                <Input
                  label="artifactId"
                  required
                  placeholder="e.g. jackson-databind"
                  error={form.formState.errors.artifactId?.message}
                  {...form.register('artifactId')}
                />
                <Input
                  label="currentVersion (optional)"
                  placeholder="e.g. 2.18.2"
                  error={form.formState.errors.currentVersion?.message}
                  {...form.register('currentVersion')}
                />
                <Input
                  label="proposedVersion"
                  required
                  placeholder="e.g. 2.18.3"
                  error={form.formState.errors.proposedVersion?.message}
                  {...form.register('proposedVersion')}
                />
                <Input
                  label="type"
                  placeholder="jar"
                  error={form.formState.errors.type?.message}
                  {...form.register('type')}
                />
                <Input
                  label="classifier (optional)"
                  placeholder="e.g. sources"
                  error={form.formState.errors.classifier?.message}
                  {...form.register('classifier')}
                />
              </div>

              {contexts.length > 0 && (
                <div className="space-y-2 border-t border-slate-100 pt-4 dark:border-slate-800">
                  <p className="text-sm font-medium text-slate-700 dark:text-slate-200">
                    Context Selection (leave empty for all contexts)
                  </p>
                  <div className="flex flex-wrap gap-2">
                    {contexts.map((ctx) => (
                      <label
                        key={ctx.contextId}
                        className="inline-flex cursor-pointer items-center gap-2 rounded-lg border border-slate-200 bg-slate-50 px-3 py-1.5 font-mono text-xs hover:bg-slate-100 dark:border-slate-700 dark:bg-slate-800/70"
                      >
                        <input
                          type="checkbox"
                          checked={selectedContextIds.includes(ctx.contextId)}
                          onChange={() => toggleContextId(ctx.contextId)}
                          className="rounded border-slate-300 text-indigo-600 focus:ring-indigo-500"
                        />
                        {ctx.contextId}
                      </label>
                    ))}
                  </div>
                </div>
              )}

              <div className="flex flex-wrap gap-6 border-t border-slate-100 pt-4 text-sm dark:border-slate-800">
                <label className="inline-flex cursor-pointer items-center gap-2">
                  <input
                    type="checkbox"
                    className="rounded border-slate-300 text-indigo-600 focus:ring-indigo-500"
                    {...form.register('mavenCentralEnabled')}
                  />
                  Maven Central enabled
                </label>
                <label className="inline-flex cursor-pointer items-center gap-2">
                  <input
                    type="checkbox"
                    className="rounded border-slate-300 text-indigo-600 focus:ring-indigo-500"
                    {...form.register('allowPomRepositories')}
                  />
                  Allow POM repositories
                </label>
                <label className="inline-flex cursor-pointer items-center gap-2">
                  <input
                    type="checkbox"
                    className="rounded border-slate-300 text-indigo-600 focus:ring-indigo-500"
                    {...form.register('offline')}
                  />
                  Offline mode
                </label>
              </div>

              <div className="flex justify-end">
                <Button
                  type="submit"
                  loading={runMutation.isPending}
                  icon={<ArrowUpCircle className="h-4 w-4" />}
                >
                  {runMutation.isPending ? 'Running Upgrade Analysis…' : 'Run Upgrade Analysis'}
                </Button>
              </div>
            </form>
          </CardContent>
        </Card>

        {runMutation.isPending && (
          <ProcessingNotice
            title="Running upgrade analysis…"
            detail="Simulating POM edits, resolving before/after dependency graphs, computing impact signatures, and grouping equivalent contexts."
          />
        )}

        {runMutation.isError && (
          <ErrorState title="Upgrade analysis failed" error={runMutation.error} />
        )}

        {knownDependencies.length > 0 && (
          <Card>
            <CardHeader>
              <CardTitle>Discovered Direct Dependencies</CardTitle>
              <CardDescription>
                Click any dependency discovered in this repository to populate the proposal form.
              </CardDescription>
            </CardHeader>
            <CardContent>
              <div className="max-h-72 overflow-y-auto rounded-lg border border-slate-200 dark:border-slate-800">
                <table className="min-w-full divide-y divide-slate-200 text-sm dark:divide-slate-800">
                  <thead className="sticky top-0 bg-slate-50 text-left text-xs font-semibold uppercase tracking-wide text-slate-500 dark:bg-slate-900 dark:text-slate-400">
                    <tr>
                      <th className="px-3 py-2">Coordinate</th>
                      <th className="px-3 py-2">Declared Version</th>
                      <th className="px-3 py-2">Source POM</th>
                      <th className="px-3 py-2 text-right">Action</th>
                    </tr>
                  </thead>
                  <tbody className="divide-y divide-slate-100 dark:divide-slate-800">
                    {knownDependencies.map((dep, idx) => (
                      <tr key={`${dep.sourceFile}-${dep.groupId}:${dep.artifactId}-${idx}`}>
                        <td className="px-3 py-2 font-mono text-xs">{dep.groupId}:{dep.artifactId}</td>
                        <td className="px-3 py-2 font-mono text-xs">{dep.version ?? 'managed'}</td>
                        <td className="px-3 py-2 font-mono text-xs text-slate-500">{dep.sourceFile}</td>
                        <td className="px-3 py-2 text-right">
                          <Button
                            variant="outline"
                            size="sm"
                            onClick={() => prefillDependency(dep.groupId, dep.artifactId, dep.version)}
                          >
                            Use
                          </Button>
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            </CardContent>
          </Card>
        )}
      </div>
    </AppShell>
  );
}
