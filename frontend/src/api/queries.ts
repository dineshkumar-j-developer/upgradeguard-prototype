import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { ApiError } from './client';
import { upgradeGuardApi } from './endpoints';
import type {
  AnalyzeProjectRequest,
  GenerateContextsRequest,
  ResolveGraphsRequest,
  UpgradeProposalRequest,
  ValidationRequest,
} from '../types/api';

export const queryKeys = {
  discovery: (projectId: string) => ['project', projectId, 'discovery'] as const,
  profiles: (projectId: string) => ['project', projectId, 'profiles'] as const,
  contexts: (projectId: string) => ['project', projectId, 'contexts'] as const,
  graphs: (projectId: string) => ['project', projectId, 'graphs'] as const,
  analysis: (analysisId: string) => ['analysis', analysisId] as const,
  comparison: (analysisId: string) => ['analysis', analysisId, 'comparison'] as const,
  signatures: (analysisId: string) => ['analysis', analysisId, 'signatures'] as const,
  groups: (analysisId: string) => ['analysis', analysisId, 'groups'] as const,
  report: (analysisId: string) => ['analysis', analysisId, 'report'] as const,
  validationRunLatest: (analysisId: string) =>
    ['analysis', analysisId, 'validation', 'runs', 'latest'] as const,
  validationRun: (analysisId: string, runId: string) =>
    ['analysis', analysisId, 'validation', 'runs', runId] as const,
};

function shouldRetry(failureCount: number, error: unknown): boolean {
  if (error instanceof ApiError) {
    // Do not auto-retry 4xx client errors (400, 404, 409, 422)
    if (error.status >= 400 && error.status < 500) {
      return false;
    }
  }
  return failureCount < 1;
}

export function useAnalyzeProject() {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (payload: AnalyzeProjectRequest) => upgradeGuardApi.analyzeProject(payload),
    onSuccess: (envelope) => {
      queryClient.setQueryData(queryKeys.discovery(envelope.data.projectId), envelope.data);
    },
  });
}

export function useProjectDiscovery(projectId: string | undefined) {
  return useQuery({
    queryKey: queryKeys.discovery(projectId ?? ''),
    queryFn: ({ signal }) => upgradeGuardApi.getDiscovery(projectId!, signal),
    enabled: Boolean(projectId),
    retry: shouldRetry,
  });
}

export function useProjectProfiles(projectId: string | undefined) {
  return useQuery({
    queryKey: queryKeys.profiles(projectId ?? ''),
    queryFn: ({ signal }) => upgradeGuardApi.getProfiles(projectId!, signal),
    enabled: Boolean(projectId),
    retry: shouldRetry,
  });
}

export function useProjectContexts(projectId: string | undefined) {
  return useQuery({
    queryKey: queryKeys.contexts(projectId ?? ''),
    queryFn: ({ signal }) => upgradeGuardApi.getContexts(projectId!, signal),
    enabled: Boolean(projectId),
    retry: shouldRetry,
  });
}

export function useGenerateContexts(projectId: string) {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (payload: GenerateContextsRequest) =>
      upgradeGuardApi.generateContexts(projectId, payload),
    onSuccess: (data) => {
      queryClient.setQueryData(queryKeys.contexts(projectId), data);
      queryClient.removeQueries({ queryKey: queryKeys.graphs(projectId) });
    },
  });
}

export function useProjectGraphs(projectId: string | undefined) {
  return useQuery({
    queryKey: queryKeys.graphs(projectId ?? ''),
    queryFn: ({ signal }) => upgradeGuardApi.getGraphs(projectId!, signal),
    enabled: Boolean(projectId),
    retry: shouldRetry,
  });
}

export function useResolveGraphs(projectId: string) {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (payload?: ResolveGraphsRequest) =>
      upgradeGuardApi.resolveGraphs(projectId, payload),
    onSuccess: (data) => {
      queryClient.setQueryData(queryKeys.graphs(projectId), data);
    },
  });
}

export function useRunUpgradeAnalysis(projectId: string) {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (payload: UpgradeProposalRequest) =>
      upgradeGuardApi.runUpgradeAnalysis(projectId, payload),
    onSuccess: (envelope) => {
      queryClient.setQueryData(queryKeys.analysis(envelope.data.analysisId), envelope.data);
    },
  });
}

export function useAnalysis(analysisId: string | undefined) {
  return useQuery({
    queryKey: queryKeys.analysis(analysisId ?? ''),
    queryFn: ({ signal }) => upgradeGuardApi.getAnalysis(analysisId!, signal),
    enabled: Boolean(analysisId),
    retry: shouldRetry,
  });
}

export function useComparison(analysisId: string | undefined) {
  return useQuery({
    queryKey: queryKeys.comparison(analysisId ?? ''),
    queryFn: ({ signal }) => upgradeGuardApi.getComparison(analysisId!, signal),
    enabled: Boolean(analysisId),
    retry: shouldRetry,
  });
}

export function useSignatures(analysisId: string | undefined) {
  return useQuery({
    queryKey: queryKeys.signatures(analysisId ?? ''),
    queryFn: ({ signal }) => upgradeGuardApi.getSignatures(analysisId!, signal),
    enabled: Boolean(analysisId),
    retry: shouldRetry,
  });
}

export function useGroups(analysisId: string | undefined) {
  return useQuery({
    queryKey: queryKeys.groups(analysisId ?? ''),
    queryFn: ({ signal }) => upgradeGuardApi.getGroups(analysisId!, signal),
    enabled: Boolean(analysisId),
    retry: shouldRetry,
  });
}

export function useRunValidation(analysisId: string) {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (payload: ValidationRequest) =>
      upgradeGuardApi.runValidation(analysisId, payload),
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: queryKeys.report(analysisId) });
    },
  });
}

export function isActiveValidationStatus(status: string | undefined): boolean {
  return status === 'QUEUED' || status === 'RUNNING' || status === 'CANCELLATION_REQUESTED';
}

export function useStartValidationRun(analysisId: string) {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (payload: ValidationRequest) =>
      upgradeGuardApi.startValidationRun(analysisId, payload),
    onSuccess: (run) => {
      queryClient.setQueryData(queryKeys.validationRunLatest(analysisId), run);
      queryClient.setQueryData(queryKeys.validationRun(analysisId, run.runId), run);
    },
  });
}

export function useLatestValidationRun(analysisId: string | undefined) {
  return useQuery({
    queryKey: queryKeys.validationRunLatest(analysisId ?? ''),
    queryFn: ({ signal }) => upgradeGuardApi.getLatestValidationRun(analysisId!, signal),
    enabled: Boolean(analysisId),
    retry: shouldRetry,
    refetchInterval: (query) => {
      const status = query.state.data?.status;
      return isActiveValidationStatus(status) ? 1000 : false;
    },
  });
}

export function useCancelValidationRun(analysisId: string) {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (runId: string) => upgradeGuardApi.cancelValidationRun(analysisId, runId),
    onSuccess: (run) => {
      queryClient.setQueryData(queryKeys.validationRunLatest(analysisId), run);
      queryClient.setQueryData(queryKeys.validationRun(analysisId, run.runId), run);
      queryClient.invalidateQueries({ queryKey: queryKeys.report(analysisId) });
    },
  });
}

export function useAnalysisReport(analysisId: string | undefined) {
  return useQuery({
    queryKey: queryKeys.report(analysisId ?? ''),
    queryFn: ({ signal }) => upgradeGuardApi.getReport(analysisId!, signal),
    enabled: Boolean(analysisId),
    retry: shouldRetry,
  });
}
