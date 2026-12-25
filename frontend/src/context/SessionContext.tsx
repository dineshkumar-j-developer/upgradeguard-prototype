import React, { createContext, useCallback, useContext, useEffect, useMemo, useState } from 'react';
import type { ProjectDiscoveryResponse, UpgradeAnalysisResponse } from '../types/api';
import type { RecentAnalysis, RecentProject } from '../types/session';

const STORAGE_KEY = 'upgradeguard_session_v1';
const MAX_HISTORY = 10;

interface StoredSession {
  activeProjectId: string | null;
  activeAnalysisId: string | null;
  recentProjects: RecentProject[];
  recentAnalyses: RecentAnalysis[];
}

const DEFAULT_SESSION: StoredSession = {
  activeProjectId: null,
  activeAnalysisId: null,
  recentProjects: [],
  recentAnalyses: [],
};

function loadSession(): StoredSession {
  try {
    const raw = window.localStorage.getItem(STORAGE_KEY);
    if (!raw) return DEFAULT_SESSION;
    const parsed = JSON.parse(raw) as Partial<StoredSession>;
    return {
      activeProjectId: typeof parsed.activeProjectId === 'string' ? parsed.activeProjectId : null,
      activeAnalysisId: typeof parsed.activeAnalysisId === 'string' ? parsed.activeAnalysisId : null,
      recentProjects: Array.isArray(parsed.recentProjects) ? parsed.recentProjects.slice(0, MAX_HISTORY) : [],
      recentAnalyses: Array.isArray(parsed.recentAnalyses) ? parsed.recentAnalyses.slice(0, MAX_HISTORY) : [],
    };
  } catch {
    return DEFAULT_SESSION;
  }
}

interface SessionContextValue extends StoredSession {
  setActiveProjectId: (projectId: string | null) => void;
  setActiveAnalysisId: (analysisId: string | null) => void;
  recordProject: (project: ProjectDiscoveryResponse) => void;
  recordAnalysis: (analysis: UpgradeAnalysisResponse) => void;
  clearSession: () => void;
}

const SessionContext = createContext<SessionContextValue | null>(null);

export function SessionProvider({ children }: { children: React.ReactNode }) {
  const [session, setSession] = useState<StoredSession>(() => loadSession());

  useEffect(() => {
    try {
      window.localStorage.setItem(STORAGE_KEY, JSON.stringify(session));
    } catch {
      // Ignore storage quota or privacy-mode failures
    }
  }, [session]);

  const setActiveProjectId = useCallback((projectId: string | null) => {
    setSession((prev) => ({ ...prev, activeProjectId: projectId }));
  }, []);

  const setActiveAnalysisId = useCallback((analysisId: string | null) => {
    setSession((prev) => ({ ...prev, activeAnalysisId: analysisId }));
  }, []);

  const recordProject = useCallback((project: ProjectDiscoveryResponse) => {
    const entry: RecentProject = {
      projectId: project.projectId,
      name: project.name,
      repositoryUrl: project.repositoryUrl,
      owner: project.owner,
      repository: project.repository,
      commitSha: project.commitSha,
      analyzedAt: project.analyzedAt,
    };
    setSession((prev) => ({
      ...prev,
      activeProjectId: project.projectId,
      recentProjects: [entry, ...prev.recentProjects.filter((p) => p.projectId !== project.projectId)].slice(
        0,
        MAX_HISTORY,
      ),
    }));
  }, []);

  const recordAnalysis = useCallback((analysis: UpgradeAnalysisResponse) => {
    const entry: RecentAnalysis = {
      analysisId: analysis.analysisId,
      projectId: analysis.projectId,
      repositoryUrl: analysis.repositoryUrl,
      groupId: analysis.proposal.groupId,
      artifactId: analysis.proposal.artifactId,
      currentVersion: analysis.proposal.currentVersion,
      proposedVersion: analysis.proposal.proposedVersion,
      analyzedAt: analysis.analyzedAt,
    };
    setSession((prev) => ({
      ...prev,
      activeProjectId: analysis.projectId,
      activeAnalysisId: analysis.analysisId,
      recentAnalyses: [entry, ...prev.recentAnalyses.filter((a) => a.analysisId !== analysis.analysisId)].slice(
        0,
        MAX_HISTORY,
      ),
    }));
  }, []);

  const clearSession = useCallback(() => {
    setSession(DEFAULT_SESSION);
  }, []);

  const value = useMemo(
    () => ({
      ...session,
      setActiveProjectId,
      setActiveAnalysisId,
      recordProject,
      recordAnalysis,
      clearSession,
    }),
    [session, setActiveProjectId, setActiveAnalysisId, recordProject, recordAnalysis, clearSession],
  );

  return <SessionContext.Provider value={value}>{children}</SessionContext.Provider>;
}

export function useSession(): SessionContextValue {
  const ctx = useContext(SessionContext);
  if (!ctx) {
    throw new Error('useSession must be used inside a SessionProvider');
  }
  return ctx;
}
