import type {
  AnalyzeProjectRequest,
  BuildContextsResponse,
  ComparisonResponse,
  ContextGraphsResponse,
  FinalAnalysisReportResponse,
  GenerateContextsRequest,
  GroupsResponse,
  LegacyGitHubRepositoryResponse,
  LegacyProjectResponse,
  ProfilesResponse,
  ProjectDiscoveryResponse,
  ResolveGraphsRequest,
  SignaturesResponse,
  UpgradeAnalysisResponse,
  UpgradeProposalRequest,
  ValidationRequest,
  ValidationResponse,
  ValidationRunDto,
} from '../types/api';
import {
  apiFetchPdf,
  apiRequest,
  apiRequestEnvelope,
  apiRequestRaw,
  triggerBlobDownload,
  type NormalizedEnvelope,
} from './client';

export const upgradeGuardApi = {
  // --------------------------------------------------------------------------
  // Project Discovery & Profiles
  // --------------------------------------------------------------------------
  analyzeProject(payload: AnalyzeProjectRequest): Promise<NormalizedEnvelope<ProjectDiscoveryResponse>> {
    return apiRequestEnvelope<ProjectDiscoveryResponse>('/projects/analyze', {
      method: 'POST',
      body: payload,
    });
  },

  getDiscovery(projectId: string, signal?: AbortSignal): Promise<ProjectDiscoveryResponse> {
    return apiRequest<ProjectDiscoveryResponse>(
      `/projects/${encodeURIComponent(projectId)}/discovery`,
      { signal },
    );
  },

  getProfiles(projectId: string, signal?: AbortSignal): Promise<ProfilesResponse> {
    return apiRequest<ProfilesResponse>(
      `/projects/${encodeURIComponent(projectId)}/profiles`,
      { signal },
    );
  },

  // --------------------------------------------------------------------------
  // Build Contexts
  // --------------------------------------------------------------------------
  generateContexts(
    projectId: string,
    payload: GenerateContextsRequest,
  ): Promise<BuildContextsResponse> {
    return apiRequest<BuildContextsResponse>(
      `/projects/${encodeURIComponent(projectId)}/contexts/generate`,
      {
        method: 'POST',
        body: payload,
      },
    );
  },

  getContexts(projectId: string, signal?: AbortSignal): Promise<BuildContextsResponse> {
    return apiRequest<BuildContextsResponse>(
      `/projects/${encodeURIComponent(projectId)}/contexts`,
      { signal },
    );
  },

  // --------------------------------------------------------------------------
  // Dependency Graphs
  // --------------------------------------------------------------------------
  resolveGraphs(
    projectId: string,
    payload?: ResolveGraphsRequest,
  ): Promise<ContextGraphsResponse> {
    return apiRequest<ContextGraphsResponse>(
      `/projects/${encodeURIComponent(projectId)}/graphs`,
      {
        method: 'POST',
        body: payload ?? {},
      },
    );
  },

  getGraphs(projectId: string, signal?: AbortSignal): Promise<ContextGraphsResponse> {
    return apiRequest<ContextGraphsResponse>(
      `/projects/${encodeURIComponent(projectId)}/graphs`,
      { signal },
    );
  },

  // --------------------------------------------------------------------------
  // Upgrade Analysis
  // --------------------------------------------------------------------------
  runUpgradeAnalysis(
    projectId: string,
    payload: UpgradeProposalRequest,
  ): Promise<NormalizedEnvelope<UpgradeAnalysisResponse>> {
    return apiRequestEnvelope<UpgradeAnalysisResponse>(
      `/projects/${encodeURIComponent(projectId)}/analysis/upgrade`,
      {
        method: 'POST',
        body: payload,
      },
    );
  },

  getAnalysis(analysisId: string, signal?: AbortSignal): Promise<UpgradeAnalysisResponse> {
    return apiRequest<UpgradeAnalysisResponse>(
      `/analysis/${encodeURIComponent(analysisId)}`,
      { signal },
    );
  },

  getComparison(analysisId: string, signal?: AbortSignal): Promise<ComparisonResponse> {
    return apiRequest<ComparisonResponse>(
      `/analysis/${encodeURIComponent(analysisId)}/comparison`,
      { signal },
    );
  },

  getSignatures(analysisId: string, signal?: AbortSignal): Promise<SignaturesResponse> {
    return apiRequest<SignaturesResponse>(
      `/analysis/${encodeURIComponent(analysisId)}/signatures`,
      { signal },
    );
  },

  getGroups(analysisId: string, signal?: AbortSignal): Promise<GroupsResponse> {
    return apiRequest<GroupsResponse>(
      `/analysis/${encodeURIComponent(analysisId)}/groups`,
      { signal },
    );
  },

  // --------------------------------------------------------------------------
  // Validation
  // --------------------------------------------------------------------------
  runValidation(
    analysisId: string,
    payload?: ValidationRequest,
  ): Promise<ValidationResponse> {
    return apiRequest<ValidationResponse>(
      `/analysis/${encodeURIComponent(analysisId)}/validation`,
      {
        method: 'POST',
        body: payload ?? {},
      },
    );
  },

  startValidationRun(
    analysisId: string,
    payload?: ValidationRequest,
  ): Promise<ValidationRunDto> {
    return apiRequest<ValidationRunDto>(
      `/analysis/${encodeURIComponent(analysisId)}/validation/runs`,
      {
        method: 'POST',
        body: payload ?? {},
      },
    );
  },

  getLatestValidationRun(
    analysisId: string,
    signal?: AbortSignal,
  ): Promise<ValidationRunDto | null> {
    return apiRequest<ValidationRunDto | null>(
      `/analysis/${encodeURIComponent(analysisId)}/validation/runs/latest`,
      { signal },
    );
  },

  getValidationRun(
    analysisId: string,
    runId: string,
    signal?: AbortSignal,
  ): Promise<ValidationRunDto> {
    return apiRequest<ValidationRunDto>(
      `/analysis/${encodeURIComponent(analysisId)}/validation/runs/${encodeURIComponent(runId)}`,
      { signal },
    );
  },

  cancelValidationRun(
    analysisId: string,
    runId: string,
  ): Promise<ValidationRunDto> {
    return apiRequest<ValidationRunDto>(
      `/analysis/${encodeURIComponent(analysisId)}/validation/runs/${encodeURIComponent(runId)}/cancel`,
      { method: 'POST' },
    );
  },

  getActiveValidationRuns(signal?: AbortSignal): Promise<ValidationRunDto[]> {
    return apiRequest<ValidationRunDto[]>('/validation/runs/active', { signal });
  },

  // --------------------------------------------------------------------------
  // Consolidated Report & PDF Download
  // --------------------------------------------------------------------------
  getReport(analysisId: string, signal?: AbortSignal): Promise<FinalAnalysisReportResponse> {
    return apiRequest<FinalAnalysisReportResponse>(
      `/analysis/${encodeURIComponent(analysisId)}/report`,
      { signal },
    );
  },

  async downloadReportPdf(analysisId: string, signal?: AbortSignal): Promise<string> {
    const safeId = analysisId.replace(/[^A-Za-z0-9._-]/g, '_');
    const fallbackFilename = `UpgradeGuard_Analysis_${safeId}.pdf`;
    const { blob, filename } = await apiFetchPdf(
      `/analysis/${encodeURIComponent(analysisId)}/report/pdf`,
      fallbackFilename,
      signal,
    );
    triggerBlobDownload(blob, filename);
    return filename;
  },

  // --------------------------------------------------------------------------
  // Legacy Raw-Payload Endpoints
  // --------------------------------------------------------------------------
  listLegacyProjects(signal?: AbortSignal): Promise<LegacyProjectResponse[]> {
    return apiRequestRaw<LegacyProjectResponse[]>('/projects', { signal });
  },

  getLegacyGitHubRepository(
    url: string,
    signal?: AbortSignal,
  ): Promise<LegacyGitHubRepositoryResponse> {
    return apiRequestRaw<LegacyGitHubRepositoryResponse>(
      `/github/repository?url=${encodeURIComponent(url)}`,
      { signal },
    );
  },
};
