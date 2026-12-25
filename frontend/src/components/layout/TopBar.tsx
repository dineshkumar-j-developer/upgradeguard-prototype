import React from 'react';
import { Link } from 'react-router-dom';
import { ChevronRight, Menu, Moon, Sun, Info } from 'lucide-react';
import { useTheme } from '../../context/ThemeContext';
import { getApiBaseUrl } from '../../api/client';

export interface BreadcrumbItem {
  label: string;
  to?: string;
}

export function TopBar({
  onOpenMobileMenu,
  breadcrumbs,
}: {
  onOpenMobileMenu: () => void;
  breadcrumbs: BreadcrumbItem[];
}) {
  const { theme, toggleTheme } = useTheme();
  const apiBase = getApiBaseUrl();

  return (
    <header className="sticky top-0 z-30 flex h-16 shrink-0 items-center justify-between gap-4 border-b border-slate-200 bg-white/90 px-4 backdrop-blur-xs sm:px-6 dark:border-slate-800 dark:bg-slate-900/90">
      <div className="flex min-w-0 items-center gap-3">
        <button
          type="button"
          onClick={onOpenMobileMenu}
          aria-label="Open navigation menu"
          className="rounded-lg p-2 text-slate-600 hover:bg-slate-100 lg:hidden dark:text-slate-300 dark:hover:bg-slate-800"
        >
          <Menu className="h-5 w-5" />
        </button>

        <nav aria-label="Breadcrumb" className="flex min-w-0 items-center gap-1.5 text-sm">
          {breadcrumbs.map((crumb, idx) => {
            const isLast = idx === breadcrumbs.length - 1;
            return (
              <React.Fragment key={`${crumb.label}-${idx}`}>
                {idx > 0 && (
                  <ChevronRight className="h-4 w-4 shrink-0 text-slate-400" aria-hidden="true" />
                )}
                {crumb.to && !isLast ? (
                  <Link
                    to={crumb.to}
                    className="truncate text-slate-500 hover:text-slate-900 dark:text-slate-400 dark:hover:text-slate-100"
                  >
                    {crumb.label}
                  </Link>
                ) : (
                  <span
                    className={
                      isLast
                        ? 'truncate font-medium text-slate-900 dark:text-slate-100'
                        : 'truncate text-slate-500 dark:text-slate-400'
                    }
                  >
                    {crumb.label}
                  </span>
                )}
              </React.Fragment>
            );
          })}
        </nav>
      </div>

      <div className="flex items-center gap-2 sm:gap-3">
        <span
          title={`Configured backend API base URL: ${apiBase}`}
          className="hidden items-center gap-1.5 rounded-full border border-slate-200 bg-slate-50 px-2.5 py-1 font-mono text-[11px] text-slate-600 md:inline-flex dark:border-slate-700 dark:bg-slate-800 dark:text-slate-300"
        >
          <Info className="h-3 w-3 shrink-0 text-indigo-500" aria-hidden="true" />
          <span className="max-w-[200px] truncate">{apiBase}</span>
        </span>

        <button
          type="button"
          onClick={toggleTheme}
          aria-label={theme === 'dark' ? 'Switch to light theme' : 'Switch to dark theme'}
          className="inline-flex h-9 w-9 items-center justify-center rounded-lg border border-slate-200 text-slate-600 transition-colors hover:bg-slate-100 hover:text-slate-900 dark:border-slate-700 dark:text-slate-300 dark:hover:bg-slate-800 dark:hover:text-slate-100"
        >
          {theme === 'dark' ? <Sun className="h-4 w-4" /> : <Moon className="h-4 w-4" />}
        </button>
      </div>
    </header>
  );
}
