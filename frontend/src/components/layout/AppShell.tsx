import React, { useState } from 'react';
import { Sidebar } from './Sidebar';
import { TopBar, type BreadcrumbItem } from './TopBar';
import { ActiveValidationBanner } from './ActiveValidationBanner';

export function AppShell({
  title,
  description,
  actions,
  breadcrumbs,
  children,
}: {
  title: string;
  description?: string;
  actions?: React.ReactNode;
  breadcrumbs: BreadcrumbItem[];
  children: React.ReactNode;
}) {
  const [mobileOpen, setMobileOpen] = useState(false);

  return (
    <div className="flex min-h-screen bg-slate-50 text-slate-900 dark:bg-slate-950 dark:text-slate-100">
      <Sidebar mobileOpen={mobileOpen} onCloseMobile={() => setMobileOpen(false)} />

      <div className="flex min-w-0 flex-1 flex-col">
        <TopBar onOpenMobileMenu={() => setMobileOpen(true)} breadcrumbs={breadcrumbs} />
        <ActiveValidationBanner />

        <main className="mx-auto w-full max-w-[1400px] flex-1 px-4 py-5 sm:px-6 lg:px-8">
          <div className="mb-5 flex flex-col gap-3 sm:flex-row sm:items-start sm:justify-between">
            <div className="min-w-0 space-y-1">
              <h1 className="text-xl font-bold tracking-tight text-slate-900 sm:text-2xl dark:text-slate-100">
                {title}
              </h1>
              {description && (
                <p className="max-w-3xl text-sm text-slate-600 dark:text-slate-400">{description}</p>
              )}
            </div>
            {actions && <div className="flex flex-wrap items-center gap-2 shrink-0">{actions}</div>}
          </div>

          {children}
        </main>

        <footer className="border-t border-slate-200 px-4 py-2.5 text-xs text-slate-500 sm:px-6 lg:px-8 dark:border-slate-800 dark:text-slate-400">
          UpgradeGuard Prototype — In-memory session storage; restarting the backend clears active sessions.
        </footer>
      </div>
    </div>
  );
}
