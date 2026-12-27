import React, {
  createContext,
  useCallback,
  useContext,
  useEffect,
  useMemo,
  useRef,
  useState,
} from 'react';
import { useQueryClient } from '@tanstack/react-query';
import { upgradeGuardApi } from '../api/endpoints';
import { isActiveValidationStatus, queryKeys } from '../api/queries';
import type { ValidationRequest, ValidationRunDto } from '../types/api';

const STORAGE_KEY = 'upgradeguard_active_validation_runs_v1';
const POLL_INTERVAL_MS = 1000;

interface PersistedRunRef {
  runId: string;
  analysisId: string;
}

function loadPersistedRefs(): PersistedRunRef[] {
  try {
    const raw = window.localStorage.getItem(STORAGE_KEY);
    if (!raw) return [];
    const parsed = JSON.parse(raw);
    if (!Array.isArray(parsed)) return [];
    return parsed.filter(
      (item): item is PersistedRunRef =>
        Boolean(item) &&
        typeof item === 'object' &&
        typeof item.runId === 'string' &&
        typeof item.analysisId === 'string',
    );
  } catch {
    return [];
  }
}

function savePersistedRefs(refs: PersistedRunRef[]): void {
  try {
    window.localStorage.setItem(STORAGE_KEY, JSON.stringify(refs.slice(0, 20)));
  } catch {
    // Ignore storage quota or privacy-mode failures.
  }
}

interface ValidationRunContextValue {
  runsById: Record<string, ValidationRunDto>;
  activeRuns: ValidationRunDto[];
  startingByAnalysis: Record<string, boolean>;
  cancellingByRunId: Record<string, boolean>;
  startRun: (analysisId: string, payload: ValidationRequest) => Promise<ValidationRunDto>;
  cancelRun: (analysisId: string, runId: string) => Promise<ValidationRunDto>;
  getLatestRunForAnalysis: (analysisId: string | undefined) => ValidationRunDto | null;
  syncLatestRunForAnalysis: (analysisId: string) => Promise<ValidationRunDto | null>;
  refreshActiveRuns: () => Promise<void>;
}

const ValidationRunContext = createContext<ValidationRunContextValue | null>(null);

export function ValidationRunProvider({ children }: { children: React.ReactNode }) {
  const queryClient = useQueryClient();
  const [runsById, setRunsById] = useState<Record<string, ValidationRunDto>>({});
  const [startingByAnalysis, setStartingByAnalysis] = useState<Record<string, boolean>>({});
  const [cancellingByRunId, setCancellingByRunId] = useState<Record<string, boolean>>({});
  const previousStatusRef = useRef<Record<string, string>>({});

  const upsertRun = useCallback(
    (run: ValidationRunDto) => {
      const prevStatus = previousStatusRef.current[run.runId];
      previousStatusRef.current[run.runId] = run.status;

      setRunsById((prev) => ({
        ...prev,
        [run.runId]: run,
      }));

      queryClient.setQueryData(queryKeys.validationRun(run.analysisId, run.runId), run);
      queryClient.setQueryData(queryKeys.validationRunLatest(run.analysisId), run);

      if (isActiveValidationStatus(prevStatus) && !isActiveValidationStatus(run.status)) {
        queryClient.invalidateQueries({ queryKey: queryKeys.report(run.analysisId) });
      }
    },
    [queryClient],
  );

  // Persist active run IDs so refresh / close+reopen can recover state immediately.
  useEffect(() => {
    const activeRefs: PersistedRunRef[] = Object.values(runsById)
      .filter((r) => isActiveValidationStatus(r.status))
      .map((r) => ({ runId: r.runId, analysisId: r.analysisId }));
    savePersistedRefs(activeRefs);
  }, [runsById]);

  const refreshActiveRuns = useCallback(async () => {
    try {
      const active = await upgradeGuardApi.getActiveValidationRuns();
      if (Array.isArray(active)) {
        for (const run of active) {
          if (run && typeof run === 'object' && typeof run.runId === 'string') {
            upsertRun(run);
          }
        }
      }
    } catch {
      // Backend might be temporarily unreachable; next poll will retry.
    }
  }, [upsertRun]);

  // Recover active runs and any persisted runs on app mount (refresh / reopen browser).
  useEffect(() => {
    let cancelled = false;
    (async () => {
      const persisted = loadPersistedRefs();
      await refreshActiveRuns();
      for (const ref of persisted) {
        if (cancelled) return;
        try {
          const run = await upgradeGuardApi.getValidationRun(ref.analysisId, ref.runId);
          if (!cancelled && run && typeof run.runId === 'string') {
            upsertRun(run);
          }
        } catch {
          // Run may have been cleared by backend restart; ignore.
        }
      }
    })();
    return () => {
      cancelled = true;
    };
  }, [refreshActiveRuns, upsertRun]);

  const activeRuns = useMemo(
    () =>
      Object.values(runsById)
        .filter((run) => isActiveValidationStatus(run.status))
        .sort((a, b) => new Date(b.startedAt).getTime() - new Date(a.startedAt).getTime()),
    [runsById],
  );

  // Global polling independent of whichever route/page is mounted.
  useEffect(() => {
    if (activeRuns.length === 0) {
      return;
    }
    const timer = window.setInterval(() => {
      for (const activeRun of activeRuns) {
        upgradeGuardApi
          .getValidationRun(activeRun.analysisId, activeRun.runId)
          .then((updated) => {
            if (updated && typeof updated.runId === 'string') {
              upsertRun(updated);
            }
          })
          .catch(() => {
            // Keep tracking; transient network failures must not cancel or drop the run.
          });
      }
    }, POLL_INTERVAL_MS);

    return () => window.clearInterval(timer);
  }, [activeRuns, upsertRun]);

  const startRun = useCallback(
    async (analysisId: string, payload: ValidationRequest) => {
      setStartingByAnalysis((prev) => ({ ...prev, [analysisId]: true }));
      try {
        const run = await upgradeGuardApi.startValidationRun(analysisId, payload);
        upsertRun(run);
        return run;
      } finally {
        setStartingByAnalysis((prev) => ({ ...prev, [analysisId]: false }));
      }
    },
    [upsertRun],
  );

  const cancelRun = useCallback(
    async (analysisId: string, runId: string) => {
      setCancellingByRunId((prev) => ({ ...prev, [runId]: true }));
      setRunsById((prev) => {
        const existing = prev[runId];
        if (!existing || !isActiveValidationStatus(existing.status)) return prev;
        return {
          ...prev,
          [runId]: {
            ...existing,
            status: 'CANCELLATION_REQUESTED',
            cancellationRequested: true,
          },
        };
      });
      try {
        const updated = await upgradeGuardApi.cancelValidationRun(analysisId, runId);
        upsertRun(updated);
        return updated;
      } finally {
        setCancellingByRunId((prev) => ({ ...prev, [runId]: false }));
      }
    },
    [upsertRun],
  );

  const getLatestRunForAnalysis = useCallback(
    (analysisId: string | undefined): ValidationRunDto | null => {
      if (!analysisId) return null;
      const matches = Object.values(runsById).filter((r) => r.analysisId === analysisId);
      if (matches.length === 0) return null;
      matches.sort((a, b) => new Date(b.startedAt).getTime() - new Date(a.startedAt).getTime());
      return matches[0];
    },
    [runsById],
  );

  const syncLatestRunForAnalysis = useCallback(
    async (analysisId: string): Promise<ValidationRunDto | null> => {
      try {
        const latest = await upgradeGuardApi.getLatestValidationRun(analysisId);
        if (latest && typeof latest === 'object' && typeof latest.runId === 'string') {
          upsertRun(latest);
          return latest;
        }
        return null;
      } catch {
        return null;
      }
    },
    [upsertRun],
  );

  const value = useMemo<ValidationRunContextValue>(
    () => ({
      runsById,
      activeRuns,
      startingByAnalysis,
      cancellingByRunId,
      startRun,
      cancelRun,
      getLatestRunForAnalysis,
      syncLatestRunForAnalysis,
      refreshActiveRuns,
    }),
    [
      runsById,
      activeRuns,
      startingByAnalysis,
      cancellingByRunId,
      startRun,
      cancelRun,
      getLatestRunForAnalysis,
      syncLatestRunForAnalysis,
      refreshActiveRuns,
    ],
  );

  return (
    <ValidationRunContext.Provider value={value}>{children}</ValidationRunContext.Provider>
  );
}

const NOOP_CONTEXT: ValidationRunContextValue = {
  runsById: {},
  activeRuns: [],
  startingByAnalysis: {},
  cancellingByRunId: {},
  startRun: async () => {
    throw new Error('ValidationRunProvider is not mounted');
  },
  cancelRun: async () => {
    throw new Error('ValidationRunProvider is not mounted');
  },
  getLatestRunForAnalysis: () => null,
  syncLatestRunForAnalysis: async () => null,
  refreshActiveRuns: async () => {},
};

export function useValidationRuns(): ValidationRunContextValue {
  return useContext(ValidationRunContext) ?? NOOP_CONTEXT;
}
