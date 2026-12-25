import React, { useEffect, useState } from 'react';
import { Link, useParams } from 'react-router-dom';
import { useForm } from 'react-hook-form';
import { zodResolver } from '@hookform/resolvers/zod';
import { ArrowRight, ChevronDown, ChevronRight, Layers, Pencil, Plus, Trash2, Play } from 'lucide-react';
import { AppShell } from '../components/layout/AppShell';
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '../components/ui/Card';
import { Button } from '../components/ui/Button';
import { Badge } from '../components/ui/Badge';
import { Alert } from '../components/ui/Alert';
import { Dialog } from '../components/ui/Dialog';
import { Input, Textarea } from '../components/ui/Field';
import { EmptyState, ErrorState, PageSkeleton, ProcessingNotice } from '../components/ui/Feedback';
import { InfoTip } from '../components/ui/Tooltip';
import { ExpandableSection } from '../components/ui/ExpandableSection';
import { ApiError } from '../api/client';
import { useGenerateContexts, useProjectContexts, useProjectProfiles } from '../api/queries';
import { useSession } from '../context/SessionContext';
import {
  formatKeyValueLines,
  parseKeyValueLines,
  parseTokenList,
  supportedEnvironmentSchema,
  type SupportedEnvironmentFormValues,
} from '../utils/validation';
import type { SupportedEnvironmentDto } from '../types/api';

const EMPTY_ENV_FORM: SupportedEnvironmentFormValues = {
  environmentId: '',
  jdkVersion: '',
  osName: '',
  osFamily: '',
  osArch: '',
  osVersion: '',
  systemPropertiesText: '',
  userPropertiesText: '',
  explicitlyActiveProfilesText: '',
  explicitlyInactiveProfilesText: '',
  origin: 'USER_SUPPLIED',
};

export function BuildContextsPage() {
  const { projectId: routeProjectId } = useParams<{ projectId: string }>();
  const { activeProjectId, setActiveProjectId } = useSession();
  const projectId = routeProjectId ?? activeProjectId ?? undefined;

  useEffect(() => {
    if (routeProjectId && routeProjectId !== activeProjectId) {
      setActiveProjectId(routeProjectId);
    }
  }, [routeProjectId, activeProjectId, setActiveProjectId]);

  const [environments, setEnvironments] = useState<SupportedEnvironmentDto[]>([]);
  const [globalActiveText, setGlobalActiveText] = useState('');
  const [globalInactiveText, setGlobalInactiveText] = useState('');
  const [dialogOpen, setDialogOpen] = useState(false);
  const [editingIndex, setEditingIndex] = useState<number | null>(null);
  const [matrixError, setMatrixError] = useState<string | null>(null);
  const [expandedContextId, setExpandedContextId] = useState<string | null>(null);

  const contextsQuery = useProjectContexts(projectId);
  const profilesQuery = useProjectProfiles(projectId);
  const generateMutation = useGenerateContexts(projectId ?? '');

  const form = useForm<SupportedEnvironmentFormValues>({
    resolver: zodResolver(supportedEnvironmentSchema),
    defaultValues: EMPTY_ENV_FORM,
  });

  if (!projectId) {
    return (
      <AppShell
        title="Build Contexts"
        description="Configure an explicit supported environment matrix to generate Maven build contexts."
        breadcrumbs={[{ label: 'Dashboard', to: '/' }, { label: 'Build Contexts' }]}
      >
        <EmptyState
          icon={<Layers className="h-6 w-6" />}
          title="No project selected"
          description="Analyze a GitHub Maven repository first before configuring build contexts."
          action={
            <Link to="/connect">
              <Button>Connect Repository</Button>
            </Link>
          }
        />
      </AppShell>
    );
  }

  const openAddDialog = () => {
    setEditingIndex(null);
    form.reset(EMPTY_ENV_FORM);
    setDialogOpen(true);
  };

  const openEditDialog = (idx: number) => {
    const env = environments[idx];
    setEditingIndex(idx);
    form.reset({
      environmentId: env.environmentId,
      jdkVersion: env.jdkVersion ?? '',
      osName: env.osName ?? '',
      osFamily: env.osFamily ?? '',
      osArch: env.osArch ?? '',
      osVersion: env.osVersion ?? '',
      systemPropertiesText: formatKeyValueLines(env.systemProperties),
      userPropertiesText: formatKeyValueLines(env.userProperties),
      explicitlyActiveProfilesText: env.explicitlyActiveProfiles.join(', '),
      explicitlyInactiveProfilesText: env.explicitlyInactiveProfiles.join(', '),
      origin: env.origin || 'USER_SUPPLIED',
    });
    setDialogOpen(true);
  };

  const handleSaveEnv = (values: SupportedEnvironmentFormValues) => {
    const sysParsed = parseKeyValueLines(values.systemPropertiesText);
    if (sysParsed.invalidLines.length > 0) {
      form.setError('systemPropertiesText', {
        message: `Invalid key=value line(s): ${sysParsed.invalidLines.join(', ')}`,
      });
      return;
    }

    const userParsed = parseKeyValueLines(values.userPropertiesText);
    if (userParsed.invalidLines.length > 0) {
      form.setError('userPropertiesText', {
        message: `Invalid key=value line(s): ${userParsed.invalidLines.join(', ')}`,
      });
      return;
    }

    const duplicateIdx = environments.findIndex(
      (e, i) => e.environmentId === values.environmentId.trim() && i !== editingIndex,
    );
    if (duplicateIdx !== -1) {
      form.setError('environmentId', {
        message: `Environment ID "${values.environmentId.trim()}" already exists in the matrix.`,
      });
      return;
    }

    const dto: SupportedEnvironmentDto = {
      environmentId: values.environmentId.trim(),
      jdkVersion: values.jdkVersion?.trim() || null,
      osName: values.osName?.trim() || null,
      osFamily: values.osFamily?.trim() || null,
      osArch: values.osArch?.trim() || null,
      osVersion: values.osVersion?.trim() || null,
      systemProperties: sysParsed.record,
      userProperties: userParsed.record,
      explicitlyActiveProfiles: parseTokenList(values.explicitlyActiveProfilesText),
      explicitlyInactiveProfiles: parseTokenList(values.explicitlyInactiveProfilesText),
      origin: values.origin.trim() || 'USER_SUPPLIED',
    };

    setEnvironments((prev) => {
      if (editingIndex !== null) {
        return prev.map((item, idx) => (idx === editingIndex ? dto : item));
      }
      return [...prev, dto];
    });
    setMatrixError(null);
    setDialogOpen(false);
  };

  const handleRemoveEnv = (idx: number) => {
    setEnvironments((prev) => prev.filter((_, i) => i !== idx));
  };

  const handleGenerate = async () => {
    if (environments.length === 0) {
      setMatrixError(
        'Add at least one explicit supported environment before generating build contexts. UpgradeGuard never invents a default environment matrix.',
      );
      return;
    }
    setMatrixError(null);
    await generateMutation.mutateAsync({
      environments,
      globalActiveProfiles: parseTokenList(globalActiveText),
      globalInactiveProfiles: parseTokenList(globalInactiveText),
    });
  };

  const contextsData = contextsQuery.data;
  const isContextsNotGenerated =
    contextsQuery.isError && contextsQuery.error instanceof ApiError && contextsQuery.error.status === 409;
  const discoveredProfiles = profilesQuery.data?.profiles ?? [];

  return (
    <AppShell
      title="Build Contexts"
      description="Define the target environments for your project."
      breadcrumbs={[
        { label: 'Dashboard', to: '/' },
        { label: 'Discovery', to: `/projects/${encodeURIComponent(projectId)}/discovery` },
        { label: 'Build Contexts' },
      ]}
      actions={
        contextsData && (
          <Link to={`/projects/${encodeURIComponent(projectId)}/graphs`}>
            <Button size="sm" icon={<ArrowRight className="h-3.5 w-3.5" />}>
              Resolve Dependency Graphs
            </Button>
          </Link>
        )
      }
    >
      <div className="space-y-5">
        <ExpandableSection
          title="How build contexts work"
          summary="Explicit environments & profile activation"
        >
          <ul className="list-inside list-disc space-y-1 text-xs text-slate-600 dark:text-slate-300">
            <li>Each build context combines a JDK version, OS metadata, properties, and profile overrides.</li>
            <li>Active profiles are evaluated per environment using Maven activation rules; inactive profiles are suppressed.</li>
            <li>System properties represent JVM/environment values (<code className="font-mono">-D</code>); user properties represent Maven CLI <code className="font-mono">-Dkey=value</code> inputs.</li>
          </ul>
        </ExpandableSection>

        {discoveredProfiles.length > 0 && (
          <Card>
            <CardContent className="py-4">
              <p className="mb-2 text-xs font-semibold uppercase tracking-wide text-slate-500 dark:text-slate-400">
                Discovered Maven Profiles ({discoveredProfiles.length})
              </p>
              <div className="flex flex-wrap gap-1.5">
                {Array.from(new Set(discoveredProfiles.map((p) => p.profileId))).map((id) => (
                  <Badge key={id} variant="purple" className="font-mono">
                    {id}
                  </Badge>
                ))}
              </div>
            </CardContent>
          </Card>
        )}

        <Card>
          <CardHeader className="flex-row flex-wrap items-center justify-between gap-3">
            <div>
              <CardTitle>Supported Environments Matrix</CardTitle>
              <CardDescription>
                {environments.length} environment{environments.length === 1 ? '' : 's'} configured for generation.
              </CardDescription>
            </div>
            <div className="flex flex-wrap items-center gap-2">
              <Button variant="outline" size="sm" onClick={openAddDialog} icon={<Plus className="h-4 w-4" />}>
                Add Environment
              </Button>
              <Button
                size="sm"
                onClick={handleGenerate}
                loading={generateMutation.isPending}
                icon={<Play className="h-4 w-4" />}
              >
                Generate Contexts
              </Button>
            </div>
          </CardHeader>
          <CardContent className="space-y-5">
            {matrixError && <Alert variant="danger">{matrixError}</Alert>}
            {generateMutation.isError && (
              <ErrorState title="Failed to generate build contexts" error={generateMutation.error} />
            )}

            {environments.length === 0 ? (
              <EmptyState
                icon={<Layers className="h-6 w-6" />}
                title="No environments configured yet"
                description="Click 'Add Environment' to define each JDK, OS, property set, and profile override you want to evaluate."
                action={
                  <Button variant="outline" onClick={openAddDialog} icon={<Plus className="h-4 w-4" />}>
                    Add First Environment
                  </Button>
                }
              />
            ) : (
              <div className="overflow-x-auto rounded-lg border border-slate-200 dark:border-slate-800">
                <table className="min-w-full divide-y divide-slate-200 text-sm dark:divide-slate-800">
                  <thead className="bg-slate-50 text-left text-xs font-semibold uppercase tracking-wide text-slate-500 dark:bg-slate-900 dark:text-slate-400">
                    <tr>
                      <th className="px-3 py-2.5">Environment ID</th>
                      <th className="px-3 py-2.5">JDK</th>
                      <th className="px-3 py-2.5">OS</th>
                      <th className="px-3 py-2.5">Profiles (+ / -)</th>
                      <th className="px-3 py-2.5">Props</th>
                      <th className="px-3 py-2.5">Origin</th>
                      <th className="px-3 py-2.5 text-right">Actions</th>
                    </tr>
                  </thead>
                  <tbody className="divide-y divide-slate-100 dark:divide-slate-800">
                    {environments.map((env, idx) => (
                      <tr key={env.environmentId}>
                        <td className="px-3 py-2.5 font-mono text-xs font-semibold">{env.environmentId}</td>
                        <td className="px-3 py-2.5 font-mono text-xs">{env.jdkVersion ?? '—'}</td>
                        <td className="px-3 py-2.5 text-xs">
                          {[env.osName, env.osFamily, env.osArch, env.osVersion].filter(Boolean).join(' / ') || '—'}
                        </td>
                        <td className="px-3 py-2.5">
                          <div className="flex flex-wrap gap-1">
                            {env.explicitlyActiveProfiles.map((p) => (
                              <Badge key={`+${p}`} variant="success">+{p}</Badge>
                            ))}
                            {env.explicitlyInactiveProfiles.map((p) => (
                              <Badge key={`-${p}`} variant="danger">-{p}</Badge>
                            ))}
                            {env.explicitlyActiveProfiles.length === 0 && env.explicitlyInactiveProfiles.length === 0 && (
                              <span className="text-xs text-slate-400">—</span>
                            )}
                          </div>
                        </td>
                        <td className="px-3 py-2.5 text-xs text-slate-600 dark:text-slate-400">
                          {Object.keys(env.systemProperties).length} sys / {Object.keys(env.userProperties).length} user
                        </td>
                        <td className="px-3 py-2.5 font-mono text-[11px]">{env.origin}</td>
                        <td className="px-3 py-2.5 text-right whitespace-nowrap">
                          <Button
                            variant="ghost"
                            size="sm"
                            aria-label={`Edit ${env.environmentId}`}
                            onClick={() => openEditDialog(idx)}
                            icon={<Pencil className="h-3.5 w-3.5" />}
                          />
                          <Button
                            variant="ghost"
                            size="sm"
                            aria-label={`Remove ${env.environmentId}`}
                            onClick={() => handleRemoveEnv(idx)}
                            icon={<Trash2 className="h-3.5 w-3.5 text-rose-500" />}
                          />
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            )}

            <div className="grid grid-cols-1 gap-4 border-t border-slate-100 pt-4 sm:grid-cols-2 dark:border-slate-800">
              <Input
                label="Global Active Profiles (optional)"
                placeholder="e.g. release, ci"
                hint="Comma-separated profile IDs forced active across all environments."
                value={globalActiveText}
                onChange={(e) => setGlobalActiveText(e.target.value)}
              />
              <Input
                label="Global Inactive Profiles (optional)"
                placeholder="e.g. dev, local"
                hint="Comma-separated profile IDs forced inactive across all environments."
                value={globalInactiveText}
                onChange={(e) => setGlobalInactiveText(e.target.value)}
              />
            </div>
          </CardContent>
        </Card>

        {generateMutation.isPending && (
          <ProcessingNotice
            title="Generating build contexts…"
            detail="Evaluating Maven profile activation rules and deduplicating identical contexts."
          />
        )}

        {contextsQuery.isLoading && <PageSkeleton />}

        {contextsQuery.isError && !isContextsNotGenerated && (
          <ErrorState
            title="Could not load generated build contexts"
            error={contextsQuery.error}
            onRetry={() => contextsQuery.refetch()}
          />
        )}

        {contextsData && (
          <Card>
            <CardHeader>
              <CardTitle>Generated Build Contexts</CardTitle>
              <CardDescription>
                Requested: {contextsData.requestedEnvironmentCount} • Unique: {contextsData.uniqueContextCount} •
                Duplicates deduplicated: {contextsData.duplicateCount}
              </CardDescription>
            </CardHeader>
            <CardContent className="space-y-4">
              {contextsData.notes.length > 0 && (
                <Alert variant="info" title="Generation Notes">
                  <ul className="list-inside list-disc space-y-1 text-xs">
                    {contextsData.notes.map((note, idx) => (
                      <li key={idx}>{note}</li>
                    ))}
                  </ul>
                </Alert>
              )}

              <div className="overflow-x-auto rounded-lg border border-slate-200 dark:border-slate-800">
                <table className="min-w-full divide-y divide-slate-200 text-sm dark:divide-slate-800">
                  <thead className="bg-slate-50 text-left text-xs font-semibold uppercase tracking-wide text-slate-500 dark:bg-slate-900 dark:text-slate-400">
                    <tr>
                      <th className="w-8 px-3 py-2.5" />
                      <th className="px-3 py-2.5">
                        <span className="inline-flex items-center gap-1">
                          Context ID
                          <InfoTip label="Build Context" content="Click any row to inspect JDK, OS, properties, and profile details." />
                        </span>
                      </th>
                      <th className="px-3 py-2.5">JDK</th>
                      <th className="px-3 py-2.5">OS</th>
                      <th className="px-3 py-2.5">Active Profiles</th>
                      <th className="px-3 py-2.5">Inactive Profiles</th>
                    </tr>
                  </thead>
                  <tbody className="divide-y divide-slate-100 dark:divide-slate-800">
                    {contextsData.contexts.map((ctx) => {
                      const isExpanded = expandedContextId === ctx.contextId;
                      return (
                        <React.Fragment key={ctx.contextId}>
                          <tr
                            className="cursor-pointer hover:bg-slate-50 dark:hover:bg-slate-800/40"
                            onClick={() => setExpandedContextId(isExpanded ? null : ctx.contextId)}
                          >
                            <td className="px-3 py-2.5">
                              <button
                                type="button"
                                aria-expanded={isExpanded}
                                aria-label={`Inspect ${ctx.contextId}`}
                                className="rounded p-0.5 text-slate-500 hover:bg-slate-100 dark:hover:bg-slate-800"
                              >
                                {isExpanded ? <ChevronDown className="h-4 w-4" /> : <ChevronRight className="h-4 w-4" />}
                              </button>
                            </td>
                            <td className="px-3 py-2.5 font-mono text-xs font-semibold">{ctx.contextId}</td>
                            <td className="px-3 py-2.5 font-mono text-xs">{ctx.jdkVersion ?? '—'}</td>
                            <td className="px-3 py-2.5 text-xs">
                              {[ctx.osName, ctx.osFamily, ctx.osArch, ctx.osVersion].filter(Boolean).join(' / ') || '—'}
                            </td>
                            <td className="px-3 py-2.5">
                              <div className="flex flex-wrap gap-1">
                                {ctx.activeProfiles.length > 0
                                  ? ctx.activeProfiles.map((p) => (
                                      <Badge key={p} variant="success">{p}</Badge>
                                    ))
                                  : <span className="text-xs text-slate-400">None</span>}
                              </div>
                            </td>
                            <td className="px-3 py-2.5">
                              <div className="flex flex-wrap gap-1">
                                {ctx.deactivatedProfiles.length > 0
                                  ? ctx.deactivatedProfiles.map((p) => (
                                      <Badge key={p} variant="neutral">{p}</Badge>
                                    ))
                                  : <span className="text-xs text-slate-400">None</span>}
                              </div>
                            </td>
                          </tr>
                          {isExpanded && (
                            <tr className="bg-slate-50/70 dark:bg-slate-900/50">
                              <td colSpan={6} className="px-4 py-3 text-xs">
                                <dl className="grid grid-cols-1 gap-3 sm:grid-cols-2 lg:grid-cols-4">
                                  <div>
                                    <dt className="text-slate-500 dark:text-slate-400">JDK Version</dt>
                                    <dd className="mt-0.5 font-mono">{ctx.jdkVersion ?? '—'}</dd>
                                  </div>
                                  <div>
                                    <dt className="text-slate-500 dark:text-slate-400">OS / Arch</dt>
                                    <dd className="mt-0.5 font-mono">
                                      {[ctx.osName, ctx.osFamily, ctx.osArch, ctx.osVersion].filter(Boolean).join(' / ') || '—'}
                                    </dd>
                                  </div>
                                  <div>
                                    <dt className="text-slate-500 dark:text-slate-400">System Properties</dt>
                                    <dd className="mt-0.5 font-mono">
                                      {Object.keys(ctx.systemProperties).length > 0
                                        ? Object.entries(ctx.systemProperties).map(([k, v]) => `${k}=${v}`).join(', ')
                                        : 'None'}
                                    </dd>
                                  </div>
                                  <div>
                                    <dt className="text-slate-500 dark:text-slate-400">User Properties</dt>
                                    <dd className="mt-0.5 font-mono">
                                      {Object.keys(ctx.userProperties).length > 0
                                        ? Object.entries(ctx.userProperties).map(([k, v]) => `${k}=${v}`).join(', ')
                                        : 'None'}
                                    </dd>
                                  </div>
                                </dl>
                              </td>
                            </tr>
                          )}
                        </React.Fragment>
                      );
                    })}
                  </tbody>
                </table>
              </div>
            </CardContent>
          </Card>
        )}
      </div>

      <Dialog
        open={dialogOpen}
        onClose={() => setDialogOpen(false)}
        title={editingIndex !== null ? 'Edit Environment' : 'Add Supported Environment'}
        description="Define the environment in which the project will be analyzed."
      >
        <form onSubmit={form.handleSubmit(handleSaveEnv)} noValidate className="space-y-4">
          <div className="grid grid-cols-1 gap-4 sm:grid-cols-2">
            <Input
              label="Environment ID"
              required
              placeholder="e.g. linux-jdk21"
              error={form.formState.errors.environmentId?.message}
              {...form.register('environmentId')}
            />
            <Input
              label="Origin"
              required
              placeholder="USER_SUPPLIED"
              error={form.formState.errors.origin?.message}
              {...form.register('origin')}
            />
            <Input
              label="JDK Version"
              placeholder="e.g. 21.0.8"
              error={form.formState.errors.jdkVersion?.message}
              {...form.register('jdkVersion')}
            />
            <Input
              label="OS Name"
              placeholder="e.g. Linux"
              error={form.formState.errors.osName?.message}
              {...form.register('osName')}
            />
            <Input
              label="OS Family"
              placeholder="e.g. unix, windows, mac"
              error={form.formState.errors.osFamily?.message}
              {...form.register('osFamily')}
            />
            <Input
              label="OS Architecture"
              placeholder="e.g. amd64, aarch64"
              error={form.formState.errors.osArch?.message}
              {...form.register('osArch')}
            />
            <Input
              label="OS Version"
              placeholder="e.g. 6.8.0"
              error={form.formState.errors.osVersion?.message}
              {...form.register('osVersion')}
            />
          </div>

          <div className="grid grid-cols-1 gap-4 sm:grid-cols-2">
            <Input
              label="Explicitly Active Profiles"
              placeholder="profile-a, profile-b"
              hint="Comma-separated profile IDs"
              {...form.register('explicitlyActiveProfilesText')}
            />
            <Input
              label="Explicitly Inactive Profiles"
              placeholder="profile-c"
              hint="Comma-separated profile IDs"
              {...form.register('explicitlyInactiveProfilesText')}
            />
          </div>

          <div className="grid grid-cols-1 gap-4 sm:grid-cols-2">
            <Textarea
              label="System Properties (key=value per line)"
              rows={3}
              placeholder="custom.prop=true"
              error={form.formState.errors.systemPropertiesText?.message}
              {...form.register('systemPropertiesText')}
            />
            <Textarea
              label="User Properties (key=value per line)"
              rows={3}
              placeholder="env=production"
              error={form.formState.errors.userPropertiesText?.message}
              {...form.register('userPropertiesText')}
            />
          </div>

          <div className="flex justify-end gap-2 border-t border-slate-100 pt-4 dark:border-slate-800">
            <Button variant="outline" onClick={() => setDialogOpen(false)}>
              Cancel
            </Button>
            <Button type="submit">
              {editingIndex !== null ? 'Save Changes' : 'Add Environment'}
            </Button>
          </div>
        </form>
      </Dialog>
    </AppShell>
  );
}
