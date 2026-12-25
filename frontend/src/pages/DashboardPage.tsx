import { Link } from 'react-router-dom';
import {
  GitBranch,
  SearchCode,
  Layers,
  Network,
  ArrowUpCircle,
  GitCompare,
  Fingerprint,
  ShieldCheck,
  FileBarChart2,
  ArrowRight,
  Trash2,
} from 'lucide-react';
import { AppShell } from '../components/layout/AppShell';
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '../components/ui/Card';
import { Button } from '../components/ui/Button';
import { Badge } from '../components/ui/Badge';
import { PrototypeBanner } from '../components/status/PrototypeBanner';
import { useSession } from '../context/SessionContext';
import { formatDateTime, shortHash } from '../utils/format';

export function DashboardPage() {
  const { activeProjectId, activeAnalysisId, recentProjects, recentAnalyses, setActiveProjectId, setActiveAnalysisId, clearSession } =
    useSession();

  const projectBase = activeProjectId ? `/projects/${encodeURIComponent(activeProjectId)}` : '';
  const analysisBase = activeAnalysisId ? `/analysis/${encodeURIComponent(activeAnalysisId)}` : '';

  const steps = [
    {
      num: 1,
      title: 'Connect Repository',
      desc: 'Submit a GitHub Maven repository URL for POM discovery.',
      to: '/connect',
      icon: GitBranch,
      done: Boolean(activeProjectId),
      available: true,
    },
    {
      num: 2,
      title: 'Project Discovery',
      desc: 'Inspect POM modules, dependencies, BOMs, and Maven profiles.',
      to: activeProjectId ? `${projectBase}/discovery` : '/discovery',
      icon: SearchCode,
      done: Boolean(activeProjectId),
      available: Boolean(activeProjectId),
    },
    {
      num: 3,
      title: 'Build Contexts',
      desc: 'Configure an explicit environment matrix and generate contexts.',
      to: activeProjectId ? `${projectBase}/contexts` : '/contexts',
      icon: Layers,
      done: false,
      available: Boolean(activeProjectId),
    },
    {
      num: 4,
      title: 'Dependency Graphs',
      desc: 'Resolve transitive dependency graphs via Maven Resolver.',
      to: activeProjectId ? `${projectBase}/graphs` : '/graphs',
      icon: Network,
      done: false,
      available: Boolean(activeProjectId),
    },
    {
      num: 5,
      title: 'Upgrade Analysis',
      desc: 'Propose a dependency upgrade and compute before/after impact.',
      to: activeProjectId ? `${projectBase}/upgrade` : '/upgrade',
      icon: ArrowUpCircle,
      done: Boolean(activeAnalysisId),
      available: Boolean(activeProjectId),
    },
    {
      num: 6,
      title: 'Comparison & Signatures',
      desc: 'Inspect diffs, conflicts, SHA-256 signatures, and context groups.',
      to: activeAnalysisId ? `${analysisBase}/comparison` : '/comparison',
      icon: GitCompare,
      done: false,
      available: Boolean(activeAnalysisId),
    },
    {
      num: 7,
      title: 'Impact Signatures',
      desc: 'Review equivalence groups and deterministic representatives.',
      to: activeAnalysisId ? `${analysisBase}/signatures` : '/signatures',
      icon: Fingerprint,
      done: false,
      available: Boolean(activeAnalysisId),
    },
    {
      num: 8,
      title: 'Validation',
      desc: 'Validate representatives via Docker (ACTUAL / SIMULATED / NOT_PERFORMED).',
      to: activeAnalysisId ? `${analysisBase}/validation` : '/validation',
      icon: ShieldCheck,
      done: false,
      available: Boolean(activeAnalysisId),
    },
    {
      num: 9,
      title: 'Reports & PDF',
      desc: 'View consolidated report and download the backend-generated PDF.',
      to: activeAnalysisId ? `${analysisBase}/report` : '/report',
      icon: FileBarChart2,
      done: false,
      available: Boolean(activeAnalysisId),
    },
  ];

  return (
    <AppShell
      title="Dashboard"
      description="Analyze Maven dependency upgrade impact across explicit build contexts, impact signatures, and representative validations."
      breadcrumbs={[{ label: 'Dashboard' }]}
      actions={
        <Link to="/connect">
          <Button icon={<GitBranch className="h-4 w-4" />}>Connect Repository</Button>
        </Link>
      }
    >
      <div className="space-y-6">
        <PrototypeBanner />

        <div className="grid grid-cols-1 gap-4 sm:grid-cols-2 lg:grid-cols-4">
          <Card>
            <CardContent className="py-5">
              <p className="text-xs font-medium uppercase tracking-wide text-slate-500 dark:text-slate-400">
                Active Project
              </p>
              <p className="mt-2 truncate font-mono text-sm font-semibold text-slate-900 dark:text-slate-100">
                {activeProjectId ? shortHash(activeProjectId, 16) : 'None selected'}
              </p>
              {activeProjectId && (
                <Link
                  to={`${projectBase}/discovery`}
                  className="mt-2 inline-flex items-center gap-1 text-xs font-medium text-indigo-600 hover:underline dark:text-indigo-400"
                >
                  Open discovery <ArrowRight className="h-3 w-3" />
                </Link>
              )}
            </CardContent>
          </Card>

          <Card>
            <CardContent className="py-5">
              <p className="text-xs font-medium uppercase tracking-wide text-slate-500 dark:text-slate-400">
                Active Analysis
              </p>
              <p className="mt-2 truncate font-mono text-sm font-semibold text-slate-900 dark:text-slate-100">
                {activeAnalysisId ? shortHash(activeAnalysisId, 16) : 'None selected'}
              </p>
              {activeAnalysisId && (
                <Link
                  to={analysisBase}
                  className="mt-2 inline-flex items-center gap-1 text-xs font-medium text-indigo-600 hover:underline dark:text-indigo-400"
                >
                  Open overview <ArrowRight className="h-3 w-3" />
                </Link>
              )}
            </CardContent>
          </Card>

          <Card>
            <CardContent className="py-5">
              <p className="text-xs font-medium uppercase tracking-wide text-slate-500 dark:text-slate-400">
                Recent Projects
              </p>
              <p className="mt-2 text-2xl font-bold tabular-nums text-slate-900 dark:text-slate-100">
                {recentProjects.length}
              </p>
              <p className="mt-1 text-xs text-slate-500 dark:text-slate-400">Tracked in browser session</p>
            </CardContent>
          </Card>

          <Card>
            <CardContent className="py-5">
              <p className="text-xs font-medium uppercase tracking-wide text-slate-500 dark:text-slate-400">
                Recent Analyses
              </p>
              <p className="mt-2 text-2xl font-bold tabular-nums text-slate-900 dark:text-slate-100">
                {recentAnalyses.length}
              </p>
              <p className="mt-1 text-xs text-slate-500 dark:text-slate-400">Tracked in browser session</p>
            </CardContent>
          </Card>
        </div>

        <Card>
          <CardHeader>
            <CardTitle>Upgrade Analysis Workflow</CardTitle>
            <CardDescription>
              Follow the sequential backend workflow from repository discovery through consolidated PDF reporting.
            </CardDescription>
          </CardHeader>
          <CardContent>
            <div className="grid grid-cols-1 gap-3 md:grid-cols-2 lg:grid-cols-3">
              {steps.map((step) => {
                const Icon = step.icon;
                return (
                  <Link
                    key={step.num}
                    to={step.to}
                    className="group flex flex-col justify-between rounded-lg border border-slate-200 p-4 transition-colors hover:border-indigo-300 hover:bg-indigo-50/40 dark:border-slate-800 dark:hover:border-indigo-700 dark:hover:bg-indigo-950/20"
                  >
                    <div className="space-y-2">
                      <div className="flex items-center justify-between">
                        <span className="inline-flex h-8 w-8 items-center justify-center rounded-lg bg-slate-100 text-slate-700 group-hover:bg-indigo-100 group-hover:text-indigo-700 dark:bg-slate-800 dark:text-slate-300 dark:group-hover:bg-indigo-950 dark:group-hover:text-indigo-300">
                          <Icon className="h-4 w-4" aria-hidden="true" />
                        </span>
                        <Badge variant={step.done ? 'success' : step.available ? 'info' : 'neutral'}>
                          {step.done ? 'Active' : `Step ${step.num}`}
                        </Badge>
                      </div>
                      <h4 className="text-sm font-semibold text-slate-900 dark:text-slate-100">
                        {step.title}
                      </h4>
                      <p className="text-xs text-slate-600 dark:text-slate-400">{step.desc}</p>
                    </div>
                  </Link>
                );
              })}
            </div>
          </CardContent>
        </Card>

        <div className="grid grid-cols-1 gap-6 lg:grid-cols-2">
          <Card>
            <CardHeader className="flex-row items-center justify-between gap-2">
              <div>
                <CardTitle>Recent Projects</CardTitle>
                <CardDescription>IDs returned by the backend in this browser.</CardDescription>
              </div>
              {recentProjects.length > 0 && (
                <Button variant="ghost" size="sm" onClick={clearSession} icon={<Trash2 className="h-3.5 w-3.5" />}>
                  Clear History
                </Button>
              )}
            </CardHeader>
            <CardContent>
              {recentProjects.length === 0 ? (
                <p className="py-4 text-sm text-slate-500 dark:text-slate-400">
                  No repositories analyzed yet. Connect a GitHub repository to begin.
                </p>
              ) : (
                <ul className="divide-y divide-slate-100 dark:divide-slate-800">
                  {recentProjects.map((project) => (
                    <li key={project.projectId} className="flex flex-wrap items-center justify-between gap-3 py-3">
                      <div className="min-w-0 flex-1">
                        <p className="truncate text-sm font-medium text-slate-900 dark:text-slate-100">
                          {project.name || `${project.owner ?? ''}/${project.repository ?? project.projectId}`}
                        </p>
                        <p className="truncate font-mono text-xs text-slate-500 dark:text-slate-400">
                          {project.repositoryUrl}
                        </p>
                        <p className="mt-0.5 text-[11px] text-slate-400">
                          {formatDateTime(project.analyzedAt)}
                          {project.commitSha ? ` • ${project.commitSha.slice(0, 7)}` : ''}
                        </p>
                      </div>
                      <Link
                        to={`/projects/${encodeURIComponent(project.projectId)}/discovery`}
                        onClick={() => setActiveProjectId(project.projectId)}
                      >
                        <Button variant="outline" size="sm">Open</Button>
                      </Link>
                    </li>
                  ))}
                </ul>
              )}
            </CardContent>
          </Card>

          <Card>
            <CardHeader>
              <CardTitle>Recent Analyses</CardTitle>
              <CardDescription>Jump back to any analysis session still in backend memory.</CardDescription>
            </CardHeader>
            <CardContent>
              {recentAnalyses.length === 0 ? (
                <p className="py-4 text-sm text-slate-500 dark:text-slate-400">
                  No upgrade analyses run yet.
                </p>
              ) : (
                <ul className="divide-y divide-slate-100 dark:divide-slate-800">
                  {recentAnalyses.map((item) => (
                    <li key={item.analysisId} className="flex flex-wrap items-center justify-between gap-3 py-3">
                      <div className="min-w-0 flex-1">
                        <p className="truncate font-mono text-xs font-semibold text-slate-900 dark:text-slate-100">
                          {item.groupId}:{item.artifactId}
                        </p>
                        <p className="mt-0.5 font-mono text-xs text-slate-600 dark:text-slate-300">
                          {item.currentVersion ?? '?'} → {item.proposedVersion}
                        </p>
                        <p className="mt-0.5 text-[11px] text-slate-400">
                          {formatDateTime(item.analyzedAt)}
                        </p>
                      </div>
                      <Link
                        to={`/analysis/${encodeURIComponent(item.analysisId)}`}
                        onClick={() => setActiveAnalysisId(item.analysisId)}
                      >
                        <Button variant="outline" size="sm">View</Button>
                      </Link>
                    </li>
                  ))}
                </ul>
              )}
            </CardContent>
          </Card>
        </div>
      </div>
    </AppShell>
  );
}
