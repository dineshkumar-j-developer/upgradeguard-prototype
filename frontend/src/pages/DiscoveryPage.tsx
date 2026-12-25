import { useEffect, useMemo, useState } from 'react';
import { Link, useParams } from 'react-router-dom';
import { ArrowRight, RefreshCw, SearchCode } from 'lucide-react';
import { AppShell } from '../components/layout/AppShell';
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '../components/ui/Card';
import { Button } from '../components/ui/Button';
import { Badge } from '../components/ui/Badge';
import { Tabs } from '../components/ui/Tabs';
import { EmptyState, ErrorState, PageSkeleton } from '../components/ui/Feedback';
import { DiagnosticsList } from '../components/ui/DiagnosticsList';
import { Pagination } from '../components/ui/Pagination';
import { InfoTip } from '../components/ui/Tooltip';
import { useProjectDiscovery, useProjectProfiles } from '../api/queries';
import { useSession } from '../context/SessionContext';
import { formatDateTime } from '../utils/format';

export function DiscoveryPage() {
  const { projectId: routeProjectId } = useParams<{ projectId: string }>();
  const { activeProjectId, setActiveProjectId } = useSession();
  const projectId = routeProjectId ?? activeProjectId ?? undefined;

  const [activeTab, setActiveTab] = useState('dependencies');
  const [search, setSearch] = useState('');
  const [scopeFilter, setScopeFilter] = useState('all');
  const [page, setPage] = useState(1);
  const PAGE_SIZE = 25;

  useEffect(() => {
    setPage(1);
  }, [activeTab, search, scopeFilter]);

  useEffect(() => {
    if (routeProjectId && routeProjectId !== activeProjectId) {
      setActiveProjectId(routeProjectId);
    }
  }, [routeProjectId, activeProjectId, setActiveProjectId]);

  const discoveryQuery = useProjectDiscovery(projectId);
  const profilesQuery = useProjectProfiles(projectId);

  const discovery = discoveryQuery.data;
  const profiles = profilesQuery.data?.profiles ?? discovery?.profiles ?? [];

  const filteredDirect = useMemo(() => {
    if (!discovery) return [];
    const q = search.trim().toLowerCase();
    return discovery.directDependencies.filter((d) => {
      if (scopeFilter !== 'all' && (d.scope ?? 'compile') !== scopeFilter) return false;
      if (!q) return true;
      return (
        d.groupId.toLowerCase().includes(q) ||
        d.artifactId.toLowerCase().includes(q) ||
        (d.version ?? '').toLowerCase().includes(q) ||
        d.sourceFile.toLowerCase().includes(q)
      );
    });
  }, [discovery, search, scopeFilter]);

  const directScopes = useMemo(() => {
    if (!discovery) return [];
    return Array.from(new Set(discovery.directDependencies.map((d) => d.scope ?? 'compile'))).sort();
  }, [discovery]);

  const paginatedDirect = useMemo(
    () => filteredDirect.slice((page - 1) * PAGE_SIZE, page * PAGE_SIZE),
    [filteredDirect, page],
  );

  const filteredManaged = useMemo(() => {
    if (!discovery) return [];
    const q = search.trim().toLowerCase();
    if (!q) return discovery.managedDependencies;
    return discovery.managedDependencies.filter(
      (d) =>
        d.groupId.toLowerCase().includes(q) ||
        d.artifactId.toLowerCase().includes(q) ||
        (d.version ?? '').toLowerCase().includes(q) ||
        d.sourceFile.toLowerCase().includes(q),
    );
  }, [discovery, search]);

  const paginatedManaged = useMemo(
    () => filteredManaged.slice((page - 1) * PAGE_SIZE, page * PAGE_SIZE),
    [filteredManaged, page],
  );

  if (!projectId) {
    return (
      <AppShell
        title="Project Discovery"
        description="Inspect Maven POM modules, dependencies, imported BOMs, profiles, and diagnostics."
        breadcrumbs={[{ label: 'Dashboard', to: '/' }, { label: 'Project Discovery' }]}
      >
        <EmptyState
          icon={<SearchCode className="h-6 w-6" />}
          title="No project selected"
          description="Connect and analyze a GitHub Maven repository first to view discovery data."
          action={
            <Link to="/connect">
              <Button>Connect Repository</Button>
            </Link>
          }
        />
      </AppShell>
    );
  }

  return (
    <AppShell
      title="Project Discovery"
      description={discovery ? discovery.repositoryUrl : `Project ${projectId}`}
      breadcrumbs={[
        { label: 'Dashboard', to: '/' },
        { label: 'Project Discovery' },
      ]}
      actions={
        <>
          <Button
            variant="outline"
            size="sm"
            onClick={() => {
              discoveryQuery.refetch();
              profilesQuery.refetch();
            }}
            loading={discoveryQuery.isFetching || profilesQuery.isFetching}
            icon={<RefreshCw className="h-3.5 w-3.5" />}
          >
            Refresh
          </Button>
          <Link to={`/projects/${encodeURIComponent(projectId)}/contexts`}>
            <Button size="sm" icon={<ArrowRight className="h-3.5 w-3.5" />}>
              Configure Build Contexts
            </Button>
          </Link>
        </>
      }
    >
      {discoveryQuery.isLoading && <PageSkeleton />}

      {discoveryQuery.isError && (
        <ErrorState
          title="Could not load project discovery"
          error={discoveryQuery.error}
          onRetry={() => discoveryQuery.refetch()}
        />
      )}

      {discovery && (
        <div className="space-y-6">
          <div className="grid grid-cols-2 gap-4 lg:grid-cols-6">
            <SummaryStat label="POM Files" value={discovery.mavenPomFiles.length} />
            <SummaryStat label="Parent POMs" value={discovery.parentPoms.length} />
            <SummaryStat label="Direct Deps" value={discovery.directDependencies.length} />
            <SummaryStat
              label="Managed Deps"
              value={discovery.managedDependencies.length}
              tip="Dependencies whose versions are controlled by dependencyManagement or imported BOMs."
            />
            <SummaryStat
              label="Imported BOMs"
              value={discovery.importedBoms.length}
              tip="Bill of Materials POMs imported with scope=import to align dependency versions."
            />
            <SummaryStat
              label="Maven Profiles"
              value={profiles.length}
              tip="Conditional build profiles activated by JDK, OS, properties, or files."
            />
          </div>

          <Card>
            <CardHeader>
              <CardTitle>{discovery.name || `${discovery.owner ?? ''}/${discovery.repository ?? 'Repository'}`}</CardTitle>
              <CardDescription>
                {discovery.description || 'No description supplied.'}
              </CardDescription>
            </CardHeader>
            <CardContent>
              <dl className="grid grid-cols-1 gap-4 text-sm sm:grid-cols-2 lg:grid-cols-4">
                <div>
                  <dt className="text-xs text-slate-500 dark:text-slate-400">Project ID</dt>
                  <dd className="mt-0.5 break-all font-mono text-xs">{discovery.projectId}</dd>
                </div>
                <div>
                  <dt className="text-xs text-slate-500 dark:text-slate-400">Default Branch</dt>
                  <dd className="mt-0.5 font-mono text-xs">{discovery.defaultBranch ?? '—'}</dd>
                </div>
                <div>
                  <dt className="text-xs text-slate-500 dark:text-slate-400">Pinned Commit SHA</dt>
                  <dd className="mt-0.5 font-mono text-xs">{discovery.commitSha ?? '—'}</dd>
                </div>
                <div>
                  <dt className="text-xs text-slate-500 dark:text-slate-400">Analyzed At</dt>
                  <dd className="mt-0.5 text-xs">{formatDateTime(discovery.analyzedAt)}</dd>
                </div>
              </dl>
            </CardContent>
          </Card>

          <Card>
            <CardContent className="space-y-4 pt-4">
              <Tabs
                activeId={activeTab}
                onChange={setActiveTab}
                tabs={[
                  { id: 'dependencies', label: 'Direct Dependencies', count: discovery.directDependencies.length },
                  { id: 'managed', label: 'Managed Dependencies', count: discovery.managedDependencies.length },
                  { id: 'boms', label: 'Imported BOMs', count: discovery.importedBoms.length },
                  { id: 'poms', label: 'POM Files & Parents', count: discovery.mavenPomFiles.length },
                  { id: 'profiles', label: 'Maven Profiles', count: profiles.length },
                  { id: 'diagnostics', label: 'Diagnostics', count: discovery.diagnostics.length },
                ]}
              />

              {(activeTab === 'dependencies' || activeTab === 'managed') && (
                <div className="flex flex-wrap items-center gap-3">
                  <input
                    type="search"
                    value={search}
                    onChange={(e) => setSearch(e.target.value)}
                    placeholder="Filter by groupId, artifactId, version, or POM path…"
                    aria-label="Filter dependencies"
                    className="block w-full max-w-md rounded-lg border border-slate-300 bg-white px-3 py-1.5 text-sm text-slate-900 placeholder:text-slate-400 focus:border-indigo-500 focus:outline-none focus:ring-2 focus:ring-indigo-500/20 dark:border-slate-700 dark:bg-slate-950 dark:text-slate-100"
                  />
                  {activeTab === 'dependencies' && directScopes.length > 1 && (
                    <select
                      value={scopeFilter}
                      onChange={(e) => setScopeFilter(e.target.value)}
                      aria-label="Filter by scope"
                      className="rounded-lg border border-slate-300 bg-white px-3 py-1.5 text-sm text-slate-900 focus:border-indigo-500 focus:outline-none focus:ring-2 focus:ring-indigo-500/20 dark:border-slate-700 dark:bg-slate-950 dark:text-slate-100"
                    >
                      <option value="all">All scopes</option>
                      {directScopes.map((s) => (
                        <option key={s} value={s}>{s}</option>
                      ))}
                    </select>
                  )}
                </div>
              )}

              {activeTab === 'dependencies' && (
                <div className="space-y-3">
                  <div className="overflow-x-auto rounded-lg border border-slate-200 dark:border-slate-800">
                    <table className="min-w-full divide-y divide-slate-200 text-sm dark:divide-slate-800">
                      <thead className="bg-slate-50 text-left text-xs font-semibold uppercase tracking-wide text-slate-500 dark:bg-slate-900 dark:text-slate-400">
                        <tr>
                          <th className="px-3 py-2.5">Coordinate</th>
                          <th className="px-3 py-2.5">Version</th>
                          <th className="px-3 py-2.5">Scope</th>
                          <th className="px-3 py-2.5">Type</th>
                          <th className="px-3 py-2.5">Source POM</th>
                        </tr>
                      </thead>
                      <tbody className="divide-y divide-slate-100 dark:divide-slate-800">
                        {paginatedDirect.map((dep, idx) => (
                          <tr key={`${dep.sourceFile}-${dep.groupId}:${dep.artifactId}-${idx}`}>
                            <td className="px-3 py-2 font-mono text-xs">
                              {dep.groupId}:{dep.artifactId}
                            </td>
                            <td className="px-3 py-2 font-mono text-xs">{dep.version ?? 'managed/inherited'}</td>
                            <td className="px-3 py-2 text-xs">
                              <Badge variant="neutral">{dep.scope ?? 'compile'}</Badge>
                              {dep.optional && <Badge variant="warning" className="ml-1">optional</Badge>}
                            </td>
                            <td className="px-3 py-2 text-xs">{dep.declarationType ?? '—'}</td>
                            <td className="px-3 py-2 font-mono text-xs text-slate-500">{dep.sourceFile}</td>
                          </tr>
                        ))}
                        {filteredDirect.length === 0 && (
                          <tr>
                            <td colSpan={5} className="px-3 py-6 text-center text-sm text-slate-500">
                              No direct dependencies found.
                            </td>
                          </tr>
                        )}
                      </tbody>
                    </table>
                  </div>
                  <Pagination
                    page={page}
                    pageSize={PAGE_SIZE}
                    totalItems={filteredDirect.length}
                    onPageChange={setPage}
                  />
                </div>
              )}

              {activeTab === 'managed' && (
                <div className="space-y-3">
                  <div className="overflow-x-auto rounded-lg border border-slate-200 dark:border-slate-800">
                    <table className="min-w-full divide-y divide-slate-200 text-sm dark:divide-slate-800">
                      <thead className="bg-slate-50 text-left text-xs font-semibold uppercase tracking-wide text-slate-500 dark:bg-slate-900 dark:text-slate-400">
                        <tr>
                          <th className="px-3 py-2.5">Coordinate</th>
                          <th className="px-3 py-2.5">Version</th>
                          <th className="px-3 py-2.5">Scope</th>
                          <th className="px-3 py-2.5">Management Type</th>
                          <th className="px-3 py-2.5">Source POM</th>
                        </tr>
                      </thead>
                      <tbody className="divide-y divide-slate-100 dark:divide-slate-800">
                        {paginatedManaged.map((dep, idx) => (
                          <tr key={`${dep.sourceFile}-${dep.groupId}:${dep.artifactId}-${idx}`}>
                            <td className="px-3 py-2 font-mono text-xs">{dep.groupId}:{dep.artifactId}</td>
                            <td className="px-3 py-2 font-mono text-xs">{dep.version ?? '—'}</td>
                            <td className="px-3 py-2 text-xs">{dep.scope ?? '—'}</td>
                            <td className="px-3 py-2 text-xs">{dep.managementType ?? '—'}</td>
                            <td className="px-3 py-2 font-mono text-xs text-slate-500">{dep.sourceFile}</td>
                          </tr>
                        ))}
                        {filteredManaged.length === 0 && (
                          <tr>
                            <td colSpan={5} className="px-3 py-6 text-center text-sm text-slate-500">
                              No managed dependencies found.
                            </td>
                          </tr>
                        )}
                      </tbody>
                    </table>
                  </div>
                  <Pagination
                    page={page}
                    pageSize={PAGE_SIZE}
                    totalItems={filteredManaged.length}
                    onPageChange={setPage}
                  />
                </div>
              )}

              {activeTab === 'boms' && (
                <div className="overflow-x-auto rounded-lg border border-slate-200 dark:border-slate-800">
                  <table className="min-w-full divide-y divide-slate-200 text-sm dark:divide-slate-800">
                    <thead className="bg-slate-50 text-left text-xs font-semibold uppercase tracking-wide text-slate-500 dark:bg-slate-900 dark:text-slate-400">
                      <tr>
                        <th className="px-3 py-2.5">BOM Coordinate</th>
                        <th className="px-3 py-2.5">Version</th>
                        <th className="px-3 py-2.5">Importing POM</th>
                      </tr>
                    </thead>
                    <tbody className="divide-y divide-slate-100 dark:divide-slate-800">
                      {discovery.importedBoms.map((bom, idx) => (
                        <tr key={`${bom.importingPom}-${bom.groupId}:${bom.artifactId}-${idx}`}>
                          <td className="px-3 py-2 font-mono text-xs">{bom.groupId}:{bom.artifactId}</td>
                          <td className="px-3 py-2 font-mono text-xs">{bom.version ?? '—'}</td>
                          <td className="px-3 py-2 font-mono text-xs text-slate-500">{bom.importingPom}</td>
                        </tr>
                      ))}
                      {discovery.importedBoms.length === 0 && (
                        <tr>
                          <td colSpan={3} className="px-3 py-6 text-center text-sm text-slate-500">
                            No imported BOMs declared.
                          </td>
                        </tr>
                      )}
                    </tbody>
                  </table>
                </div>
              )}

              {activeTab === 'poms' && (
                <div className="space-y-4">
                  <div>
                    <h4 className="mb-2 text-sm font-semibold text-slate-900 dark:text-slate-100">
                      Detected Build Files
                    </h4>
                    <div className="overflow-x-auto rounded-lg border border-slate-200 dark:border-slate-800">
                      <table className="min-w-full divide-y divide-slate-200 text-sm dark:divide-slate-800">
                        <thead className="bg-slate-50 text-left text-xs font-semibold uppercase tracking-wide text-slate-500 dark:bg-slate-900 dark:text-slate-400">
                          <tr>
                            <th className="px-3 py-2.5">Path</th>
                            <th className="px-3 py-2.5">Build Tool</th>
                            <th className="px-3 py-2.5">Role</th>
                          </tr>
                        </thead>
                        <tbody className="divide-y divide-slate-100 dark:divide-slate-800">
                          {discovery.detectedFiles.map((file) => (
                            <tr key={file.filePath}>
                              <td className="px-3 py-2 font-mono text-xs">{file.filePath}</td>
                              <td className="px-3 py-2"><Badge variant="info">{file.buildTool}</Badge></td>
                              <td className="px-3 py-2"><Badge variant="neutral">{file.role}</Badge></td>
                            </tr>
                          ))}
                        </tbody>
                      </table>
                    </div>
                  </div>

                  {discovery.parentPoms.length > 0 && (
                    <div>
                      <h4 className="mb-2 text-sm font-semibold text-slate-900 dark:text-slate-100">
                        Parent POM Declarations
                      </h4>
                      <div className="overflow-x-auto rounded-lg border border-slate-200 dark:border-slate-800">
                        <table className="min-w-full divide-y divide-slate-200 text-sm dark:divide-slate-800">
                          <thead className="bg-slate-50 text-left text-xs font-semibold uppercase tracking-wide text-slate-500 dark:bg-slate-900 dark:text-slate-400">
                            <tr>
                              <th className="px-3 py-2.5">Source File</th>
                              <th className="px-3 py-2.5">Parent Coordinate</th>
                              <th className="px-3 py-2.5">Version</th>
                              <th className="px-3 py-2.5">Relative Path</th>
                            </tr>
                          </thead>
                          <tbody className="divide-y divide-slate-100 dark:divide-slate-800">
                            {discovery.parentPoms.map((p, idx) => (
                              <tr key={`${p.sourceFile}-${idx}`}>
                                <td className="px-3 py-2 font-mono text-xs">{p.sourceFile}</td>
                                <td className="px-3 py-2 font-mono text-xs">{p.groupId}:{p.artifactId}</td>
                                <td className="px-3 py-2 font-mono text-xs">{p.version ?? '—'}</td>
                                <td className="px-3 py-2 font-mono text-xs text-slate-500">{p.relativePath ?? '—'}</td>
                              </tr>
                            ))}
                          </tbody>
                        </table>
                      </div>
                    </div>
                  )}
                </div>
              )}

              {activeTab === 'profiles' && (
                <div className="overflow-x-auto rounded-lg border border-slate-200 dark:border-slate-800">
                  <table className="min-w-full divide-y divide-slate-200 text-sm dark:divide-slate-800">
                    <thead className="bg-slate-50 text-left text-xs font-semibold uppercase tracking-wide text-slate-500 dark:bg-slate-900 dark:text-slate-400">
                      <tr>
                        <th className="px-3 py-2.5">Profile ID</th>
                        <th className="px-3 py-2.5">Source File</th>
                        <th className="px-3 py-2.5">Default</th>
                        <th className="px-3 py-2.5">JDK</th>
                        <th className="px-3 py-2.5">OS Condition</th>
                        <th className="px-3 py-2.5">Property / File Activation</th>
                      </tr>
                    </thead>
                    <tbody className="divide-y divide-slate-100 dark:divide-slate-800">
                      {profiles.map((p, idx) => {
                        const osParts = [
                          p.osName && `name=${p.osName}`,
                          p.osFamily && `family=${p.osFamily}`,
                          p.osArch && `arch=${p.osArch}`,
                          p.osVersion && `version=${p.osVersion}`,
                        ].filter(Boolean);
                        const propText = p.propertyName
                          ? `${p.propertyNameNegated ? '!' : ''}${p.propertyName}${p.propertyValue ? `${p.propertyValueNegated ? '!=' : '='}${p.propertyValue}` : ''}`
                          : null;
                        return (
                          <tr key={`${p.sourceFile}-${p.profileId}-${idx}`}>
                            <td className="px-3 py-2 font-mono text-xs font-semibold">{p.profileId}</td>
                            <td className="px-3 py-2 font-mono text-xs text-slate-500">{p.sourceFile}</td>
                            <td className="px-3 py-2">
                              {p.activeByDefault ? <Badge variant="success">yes</Badge> : <Badge variant="neutral">no</Badge>}
                            </td>
                            <td className="px-3 py-2 font-mono text-xs">{p.jdk ?? '—'}</td>
                            <td className="px-3 py-2 font-mono text-xs">{osParts.join(', ') || '—'}</td>
                            <td className="px-3 py-2 font-mono text-xs">
                              {[
                                propText && `prop:${propText}`,
                                p.fileExists && `exists:${p.fileExists}`,
                                p.fileMissing && `missing:${p.fileMissing}`,
                              ]
                                .filter(Boolean)
                                .join('; ') || '—'}
                            </td>
                          </tr>
                        );
                      })}
                      {profiles.length === 0 && (
                        <tr>
                          <td colSpan={6} className="px-3 py-6 text-center text-sm text-slate-500">
                            No Maven profiles declared in discovered POM files.
                          </td>
                        </tr>
                      )}
                    </tbody>
                  </table>
                </div>
              )}

              {activeTab === 'diagnostics' && (
                <DiagnosticsList
                  diagnostics={discovery.diagnostics}
                  emptyMessage="No discovery diagnostics or warnings reported."
                />
              )}
            </CardContent>
          </Card>
        </div>
      )}
    </AppShell>
  );
}

function SummaryStat({ label, value, tip }: { label: string; value: number; tip?: string }) {
  return (
    <Card>
      <CardContent className="py-4">
        <p className="flex items-center gap-1 text-xs font-medium text-slate-500 dark:text-slate-400">
          <span>{label}</span>
          {tip && <InfoTip label={label} content={tip} />}
        </p>
        <p className="mt-1 text-2xl font-bold tabular-nums text-slate-900 dark:text-slate-100">
          {value}
        </p>
      </CardContent>
    </Card>
  );
}
