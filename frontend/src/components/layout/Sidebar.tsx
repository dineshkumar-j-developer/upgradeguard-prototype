import React from 'react';
import { NavLink } from 'react-router-dom';
import {
  LayoutDashboard,
  GitBranch,
  SearchCode,
  Layers,
  Network,
  ArrowUpCircle,
  GitCompare,
  Fingerprint,
  ShieldCheck,
  FileBarChart2,
  X,
  Shield,
} from 'lucide-react';
import { cn } from '../../utils/cn';
import { useSession } from '../../context/SessionContext';

export interface NavItem {
  label: string;
  to: string;
  icon: React.ComponentType<{ className?: string }>;
  requiresProject?: boolean;
  requiresAnalysis?: boolean;
}

export function useNavItems(): NavItem[] {
  const { activeProjectId, activeAnalysisId } = useSession();
  const projectBase = activeProjectId ? `/projects/${encodeURIComponent(activeProjectId)}` : '';
  const analysisBase = activeAnalysisId ? `/analysis/${encodeURIComponent(activeAnalysisId)}` : '';

  return [
    { label: 'Dashboard', to: '/', icon: LayoutDashboard },
    { label: 'Connect Repository', to: '/connect', icon: GitBranch },
    {
      label: 'Project Discovery',
      to: activeProjectId ? `${projectBase}/discovery` : '/discovery',
      icon: SearchCode,
      requiresProject: true,
    },
    {
      label: 'Build Contexts',
      to: activeProjectId ? `${projectBase}/contexts` : '/contexts',
      icon: Layers,
      requiresProject: true,
    },
    {
      label: 'Dependency Graphs',
      to: activeProjectId ? `${projectBase}/graphs` : '/graphs',
      icon: Network,
      requiresProject: true,
    },
    {
      label: 'Upgrade Analysis',
      to: activeProjectId ? `${projectBase}/upgrade` : '/upgrade',
      icon: ArrowUpCircle,
      requiresProject: true,
    },
    {
      label: 'Dependency Comparison',
      to: activeAnalysisId ? `${analysisBase}/comparison` : '/comparison',
      icon: GitCompare,
      requiresAnalysis: true,
    },
    {
      label: 'Impact Signatures',
      to: activeAnalysisId ? `${analysisBase}/signatures` : '/signatures',
      icon: Fingerprint,
      requiresAnalysis: true,
    },
    {
      label: 'Validation',
      to: activeAnalysisId ? `${analysisBase}/validation` : '/validation',
      icon: ShieldCheck,
      requiresAnalysis: true,
    },
    {
      label: 'Reports',
      to: activeAnalysisId ? `${analysisBase}/report` : '/report',
      icon: FileBarChart2,
      requiresAnalysis: true,
    },
  ];
}

export function Sidebar({
  mobileOpen,
  onCloseMobile,
}: {
  mobileOpen: boolean;
  onCloseMobile: () => void;
}) {
  const navItems = useNavItems();
  const { activeProjectId, activeAnalysisId } = useSession();

  React.useEffect(() => {
    if (!mobileOpen) return;
    const handleKey = (e: KeyboardEvent) => {
      if (e.key === 'Escape') onCloseMobile();
    };
    document.addEventListener('keydown', handleKey);
    return () => document.removeEventListener('keydown', handleKey);
  }, [mobileOpen, onCloseMobile]);

  const content = (
    <div className="flex h-full flex-col bg-slate-950 text-slate-200">
      <div className="flex h-16 items-center justify-between border-b border-slate-800 px-5">
        <NavLink
          to="/"
          onClick={onCloseMobile}
          className="flex items-center gap-2.5 text-white focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-indigo-400 rounded-md"
        >
          <span className="flex h-8 w-8 items-center justify-center rounded-lg bg-indigo-600 text-white">
            <Shield className="h-4.5 w-4.5" aria-hidden="true" />
          </span>
          <div className="leading-tight">
            <span className="block text-sm font-semibold tracking-tight">UpgradeGuard</span>
            <span className="block text-[10px] font-medium uppercase tracking-wider text-slate-400">
              Prototype
            </span>
          </div>
        </NavLink>
        <button
          type="button"
          onClick={onCloseMobile}
          aria-label="Close navigation menu"
          className="rounded-lg p-1 text-slate-400 hover:bg-slate-800 hover:text-white lg:hidden"
        >
          <X className="h-5 w-5" />
        </button>
      </div>

      <nav aria-label="Primary navigation" className="flex-1 space-y-1 overflow-y-auto px-3 py-4">
        {navItems.map((item) => {
          const Icon = item.icon;
          const inactivePrereq =
            (item.requiresProject && !activeProjectId) ||
            (item.requiresAnalysis && !activeAnalysisId);

          return (
            <NavLink
              key={item.label}
              to={item.to}
              end={item.to === '/'}
              onClick={onCloseMobile}
              className={({ isActive }) =>
                cn(
                  'group flex items-center gap-3 rounded-lg px-3 py-2 text-sm font-medium transition-colors',
                  isActive
                    ? 'bg-indigo-600/90 text-white shadow-xs'
                    : inactivePrereq
                      ? 'text-slate-400 hover:bg-slate-900 hover:text-slate-200'
                      : 'text-slate-300 hover:bg-slate-900 hover:text-white',
                )
              }
            >
              <Icon className="h-4 w-4 shrink-0" aria-hidden="true" />
              <span className="truncate">{item.label}</span>
            </NavLink>
          );
        })}
      </nav>

      <div className="border-t border-slate-800 p-4 text-xs text-slate-400">
        <p className="font-medium text-slate-300">Active Session</p>
        <dl className="mt-2 space-y-1.5 font-mono text-[11px]">
          <div className="flex items-center justify-between gap-2">
            <dt className="text-slate-500">Project</dt>
            <dd className="truncate text-slate-300" title={activeProjectId ?? 'None'}>
              {activeProjectId ? `${activeProjectId.slice(0, 8)}…` : 'None'}
            </dd>
          </div>
          <div className="flex items-center justify-between gap-2">
            <dt className="text-slate-500">Analysis</dt>
            <dd className="truncate text-slate-300" title={activeAnalysisId ?? 'None'}>
              {activeAnalysisId ? `${activeAnalysisId.slice(0, 8)}…` : 'None'}
            </dd>
          </div>
        </dl>
      </div>
    </div>
  );

  return (
    <>
      <aside className="hidden w-64 shrink-0 border-r border-slate-800 lg:block">
        <div className="sticky top-0 h-screen">{content}</div>
      </aside>

      {mobileOpen && (
        <div className="fixed inset-0 z-50 flex lg:hidden">
          <div
            className="fixed inset-0 bg-slate-950/60 backdrop-blur-xs"
            onClick={onCloseMobile}
            aria-hidden="true"
          />
          <aside className="relative z-10 w-64 max-w-[85vw]">{content}</aside>
        </div>
      )}
    </>
  );
}
