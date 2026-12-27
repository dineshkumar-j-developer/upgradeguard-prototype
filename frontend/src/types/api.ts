// ============================================================================
// UpgradeGuard Backend API Types
// Derived directly from backend Java DTOs & domain records.
// ============================================================================

export type BuildTool = 'MAVEN' | 'GRADLE' | 'GRADLE_KOTLIN';

export type DependencyFileRole =
  | 'ROOT_BUILD'
  | 'MODULE_BUILD'
  | 'BUILD_INFRASTRUCTURE'
  | 'TEST_FIXTURE'
  | 'EXAMPLE_PROJECT'
  | 'DOCUMENTATION';

export type EffectiveModelStatus = 'SUCCESS' | 'PARTIAL' | 'FAILED';

export type ResolutionStatus = 'SUCCESS' | 'PARTIAL' | 'FAILED';

export type DependencyEdgeOutcome =
  | 'SELECTED'
  | 'OMITTED_FOR_CONFLICT'
  | 'OMITTED_FOR_DUPLICATE'
  | 'RELOCATED'
  | 'DEPTH_LIMIT_EXCEEDED'
  | 'UNRESOLVED';

export type UpgradeOriginType =
  | 'DIRECT_DEPENDENCY'
  | 'PROFILE_DEPENDENCY'
  | 'DEPENDENCY_MANAGEMENT'
  | 'PROFILE_DEPENDENCY_MANAGEMENT'
  | 'PROPERTY'
  | 'PARENT_POM'
  | 'IMPORTED_BOM'
  | 'DEPENDENCY_MANAGEMENT_OVERRIDE'
  | 'NOT_FOUND';

export type ValidationStatus = 'ACTUAL' | 'SIMULATED' | 'NOT_PERFORMED';

export type ValidationBuildOutcome =
  | 'SUCCESS'
  | 'FAILURE'
  | 'TIMEOUT'
  | 'RESOURCE_EXHAUSTED'
  | 'ERROR'
  | 'CANCELLED'
  | 'NOT_APPLICABLE';

export type ValidationRunStatus =
  | 'QUEUED'
  | 'RUNNING'
  | 'CANCELLATION_REQUESTED'
  | 'CANCELLED'
  | 'PASS'
  | 'FAIL'
  | 'TIMEOUT'
  | 'ERROR';

export type ValidationGoalValue = 'validate' | 'compile' | 'test' | 'verify';

export type OverallAnalysisStatus =
  | 'READY_FOR_REVIEW'
  | 'ATTENTION_REQUIRED'
  | 'VALIDATION_FAILED'
  | 'INCOMPLETE_RESOLUTION';

// ----------------------------------------------------------------------------
// Standard Response Envelope
// ----------------------------------------------------------------------------

export interface DiscoveryDiagnostic {
  sourceFile: string | null;
  severity: string;
  message: string;
}

export interface ApiResponse<T> {
  success: boolean;
  status: number;
  message: string;
  data: T;
  diagnostics: DiscoveryDiagnostic[];
  errors: Record<string, string>;
  timestamp: string;
}

export interface ProblemDetail {
  type?: string;
  title?: string;
  status?: number;
  detail?: string;
  instance?: string;
}

// ----------------------------------------------------------------------------
// Discovery & Profiles
// ----------------------------------------------------------------------------

export interface AnalyzeProjectRequest {
  repositoryUrl: string;
  name?: string;
  description?: string;
}

export interface DetectedDependencyFile {
  fileName: string;
  filePath: string;
  downloadUrl: string | null;
  buildTool: BuildTool;
  role: DependencyFileRole;
}

export interface ParentPomInfoDto {
  sourceFile: string;
  groupId: string | null;
  artifactId: string | null;
  version: string | null;
  relativePath: string | null;
}

export interface DependencyDeclaration {
  groupId: string;
  artifactId: string;
  version: string | null;
  scope: string | null;
  optional: boolean;
  sourceFile: string;
  declarationType: string | null;
}

export interface ManagedDependency {
  groupId: string;
  artifactId: string;
  version: string | null;
  scope: string | null;
  optional: boolean;
  sourceFile: string;
  managementType: string | null;
  managementSource: string | null;
}

export interface ImportedBom {
  importingPom: string;
  groupId: string;
  artifactId: string;
  version: string | null;
}

export interface MavenProfileDefinition {
  sourceFile: string;
  profileId: string;
  activationPresent: boolean;
  activeByDefault: boolean;
  jdk: string | null;
  osName: string | null;
  osFamily: string | null;
  osArch: string | null;
  osVersion: string | null;
  propertyName: string | null;
  propertyValue: string | null;
  propertyNameNegated: boolean;
  propertyValueNegated: boolean;
  fileExists: string | null;
  fileMissing: string | null;
}

export interface ProjectDiscoveryResponse {
  projectId: string;
  name: string | null;
  description: string | null;
  repositoryUrl: string;
  owner: string | null;
  repository: string | null;
  defaultBranch: string | null;
  commitSha: string | null;
  analyzedAt: string;
  detectedFiles: DetectedDependencyFile[];
  mavenPomFiles: string[];
  parentPoms: ParentPomInfoDto[];
  directDependencies: DependencyDeclaration[];
  managedDependencies: ManagedDependency[];
  importedBoms: ImportedBom[];
  profiles: MavenProfileDefinition[];
  diagnostics: DiscoveryDiagnostic[];
}

export interface ProfilesResponse {
  projectId: string;
  profileCount: number;
  profiles: MavenProfileDefinition[];
}

// ----------------------------------------------------------------------------
// Build Contexts
// ----------------------------------------------------------------------------

export interface SupportedEnvironmentDto {
  environmentId: string;
  jdkVersion: string | null;
  osName: string | null;
  osFamily: string | null;
  osArch: string | null;
  osVersion: string | null;
  systemProperties: Record<string, string>;
  userProperties: Record<string, string>;
  explicitlyActiveProfiles: string[];
  explicitlyInactiveProfiles: string[];
  origin: string;
}

export interface GenerateContextsRequest {
  environments: SupportedEnvironmentDto[];
  globalActiveProfiles: string[];
  globalInactiveProfiles: string[];
}

export interface BuildContextDto {
  contextId: string;
  jdkVersion: string | null;
  osName: string | null;
  osFamily: string | null;
  osArch: string | null;
  osVersion: string | null;
  systemProperties: Record<string, string>;
  userProperties: Record<string, string>;
  explicitlyActiveProfiles: string[];
  explicitlyInactiveProfiles: string[];
  activeProfiles: string[];
  deactivatedProfiles: string[];
  origin: string | null;
}

export interface BuildContextsResponse {
  projectId: string;
  contexts: BuildContextDto[];
  activeProfileDefinitionsByContextId: Record<string, MavenProfileDefinition[]>;
  requestedEnvironmentCount: number;
  uniqueContextCount: number;
  duplicateCount: number;
  notes: string[];
}

// ----------------------------------------------------------------------------
// Dependency Graphs
// ----------------------------------------------------------------------------

export interface ResolveGraphsRequest {
  contextIds?: string[];
  mavenCentralEnabled?: boolean;
  allowPomRepositories?: boolean;
  offline?: boolean;
}

export interface DependencyNodeInfo {
  nodeId: string;
  groupId: string;
  artifactId: string;
  version: string | null;
  type: string;
  classifier: string;
  scope: string;
  optional: boolean;
  direct: boolean;
  minDepth: number;
  resolved: boolean;
  managedVersion: boolean;
  managedScope: boolean;
  relocatedFrom: string[];
  paths: string[][];
  resolutionError: string | null;
}

export interface DependencyEdgeInfo {
  parentNodeId: string;
  childNodeId: string;
  groupId: string;
  artifactId: string;
  declaredVersion: string | null;
  resolvedVersion: string | null;
  scope: string | null;
  originalScope: string | null;
  optional: boolean;
  depth: number;
  outcome: DependencyEdgeOutcome;
  winnerNodeId: string | null;
  winnerVersion: string | null;
  path: string[];
  reason: string | null;
}

export interface DependencyConflictInfo {
  artifactKey: string;
  selectedNodeId: string | null;
  selectedVersion: string | null;
  omittedVersion: string | null;
  winnerPath: string | null;
  omittedPath: string | null;
  reason: string | null;
}

export interface UnresolvedArtifactInfo {
  coordinate: string;
  reason: string | null;
  repositoryInfo: string | null;
}

export interface ModuleDependencyGraph {
  sourceFile: string;
  rootNodeId: string | null;
  status: ResolutionStatus;
  nodes: DependencyNodeInfo[];
  edges: DependencyEdgeInfo[];
  conflicts: DependencyConflictInfo[];
  unresolvedArtifacts: UnresolvedArtifactInfo[];
  diagnostics: DiscoveryDiagnostic[];
}

export interface ContextGraphDto {
  contextId: string;
  status: ResolutionStatus;
  effectiveModelStatus: EffectiveModelStatus | null;
  activeProfileIds: string[];
  moduleGraphs: ModuleDependencyGraph[];
  diagnostics: DiscoveryDiagnostic[];
  failureReason: string | null;
}

export interface ContextGraphsResponse {
  projectId: string;
  contextCount: number;
  graphs: ContextGraphDto[];
}

// ----------------------------------------------------------------------------
// Upgrade Proposal, Analysis, Comparison
// ----------------------------------------------------------------------------

export interface UpgradeProposal {
  groupId: string;
  artifactId: string;
  currentVersion: string | null;
  proposedVersion: string;
  type: string;
  classifier: string;
}

export interface UpgradeProposalRequest {
  groupId: string;
  artifactId: string;
  currentVersion?: string | null;
  proposedVersion: string;
  type?: string;
  classifier?: string;
  contextIds?: string[];
  mavenCentralEnabled?: boolean;
  allowPomRepositories?: boolean;
  offline?: boolean;
}

export interface AppliedUpgradeModification {
  sourceFile: string;
  originType: UpgradeOriginType;
  locationDetail: string | null;
  propertyName: string | null;
  previousValue: string | null;
  newValue: string | null;
  applied: boolean;
  note: string | null;
}

export interface VersionChange {
  artifactKey: string;
  groupId: string;
  artifactId: string;
  type: string;
  classifier: string;
  beforeVersion: string | null;
  afterVersion: string | null;
  beforeScope: string | null;
  afterScope: string | null;
  beforeDirect: boolean;
  afterDirect: boolean;
  beforePaths: string[][];
  afterPaths: string[][];
}

export interface RelationshipChange {
  artifactKey: string;
  changeType: string;
  detail: string | null;
  beforePath: string | null;
  afterPath: string | null;
}

export interface ContextComparisonDto {
  contextId: string;
  activeProfileIds: string[];
  beforeStatus: ResolutionStatus;
  afterStatus: ResolutionStatus;
  appliedModifications: AppliedUpgradeModification[];
  addedDependencies: DependencyNodeInfo[];
  removedDependencies: DependencyNodeInfo[];
  upgradedDependencies: VersionChange[];
  downgradedDependencies: VersionChange[];
  otherVersionOrScopeChanges: VersionChange[];
  unchangedDependencyCoordinates: string[];
  relationshipChanges: RelationshipChange[];
  potentialConflicts: DependencyConflictInfo[];
  resolvedConflicts: DependencyConflictInfo[];
  beforeUnresolvedArtifacts: UnresolvedArtifactInfo[];
  afterUnresolvedArtifacts: UnresolvedArtifactInfo[];
  hasGraphChanges: boolean;
  hasPotentialConflicts: boolean;
  hasResolutionFailures: boolean;
  failureSummary: string | null;
}

export interface ComparisonResponse {
  analysisId: string;
  projectId: string;
  proposal: UpgradeProposal;
  comparisons: ContextComparisonDto[];
}

// ----------------------------------------------------------------------------
// Impact Signatures & Context Reduction
// ----------------------------------------------------------------------------

export interface ImpactSignaturePayload {
  beforeStatus: ResolutionStatus;
  afterStatus: ResolutionStatus;
  hasResolutionFailures: boolean;
  unresolvedBefore: string[];
  unresolvedAfter: string[];
  addedDependencies: string[];
  removedDependencies: string[];
  versionChanges: string[];
  relationshipChanges: string[];
  addedConflicts: string[];
  removedConflicts: string[];
}

export interface ImpactSignature {
  contextId: string;
  signatureHash: string;
  canonicalJson: string | null;
  payload: ImpactSignaturePayload | null;
  equivalenceScope: string | null;
}

export interface SignaturesResponse {
  analysisId: string;
  projectId: string;
  signatureCount: number;
  distinctSignatureCount: number;
  signatures: ImpactSignature[];
}

export interface ContextGroup {
  groupId: string;
  signatureHash: string;
  representativeContextId: string;
  representativeSelectionReason: string | null;
  memberContextIds: string[];
  memberCount: number;
  beforeStatus: ResolutionStatus;
  afterStatus: ResolutionStatus;
  payload: ImpactSignaturePayload | null;
  equivalenceNote: string | null;
}

export interface ContextReductionResult {
  originalContextCount: number;
  distinctSignatureCount: number;
  groupCount: number;
  representativeContextCount: number;
  reductionCount: number;
  reductionPercentage: number;
  groups: ContextGroup[];
  limitations: string[];
}

export interface GroupsResponse {
  analysisId: string;
  projectId: string;
  reduction: ContextReductionResult;
}

export interface UpgradeAnalysisResponse {
  analysisId: string;
  projectId: string;
  repositoryUrl: string;
  analyzedAt: string;
  proposal: UpgradeProposal;
  contextCount: number;
  distinctSignatureCount: number;
  reductionCount: number;
  reductionPercentage: number;
  hasAnyGraphChanges: boolean;
  hasAnyPotentialConflicts: boolean;
  hasAnyResolutionFailures: boolean;
  comparisons: ContextComparisonDto[];
  signatures: ImpactSignature[];
  reduction: ContextReductionResult;
}

// ----------------------------------------------------------------------------
// Validation
// ----------------------------------------------------------------------------

export interface ValidationRequest {
  goal?: ValidationGoalValue;
  timeoutSeconds?: number | null;
  unlimitedTimeout?: boolean;
  simulateWhenUnavailable?: boolean;
  networkIsolated?: boolean;
}

export interface RepresentativeValidationResult {
  contextId: string;
  groupId: string;
  signatureHash: string;
  memberContextIds: string[];
  validationStatus: ValidationStatus;
  buildOutcome: ValidationBuildOutcome;
  goal: string;
  command: string | null;
  jdkVersion: string | null;
  mavenVersion: string | null;
  osName: string | null;
  activeProfiles: string[];
  inactiveProfiles: string[];
  startedAt: string | null;
  finishedAt: string | null;
  durationMs: number;
  exitCode: number | null;
  timedOut: boolean;
  stdout: string | null;
  stderr: string | null;
  reason: string | null;
  limitations: string[];
}

export interface ValidationSummaryDto {
  totalRepresentatives: number;
  actualCount: number;
  simulatedCount: number;
  notPerformedCount: number;
  passedCount: number;
  failedCount: number;
  timedOutCount: number;
  resourceExhaustedCount?: number;
  cancelledCount?: number;
  errorCount?: number;
  results: RepresentativeValidationResult[];
}

export type ValidationExecutionStage =
  | 'QUEUED'
  | 'PREPARING'
  | 'SOURCE_PREPARATION'
  | 'DOCKER_STARTING'
  | 'DEPENDENCY_RESOLUTION'
  | 'COMPILING'
  | 'RUNNING_TESTS'
  | 'COLLECTING_RESULTS'
  | 'COMPLETED';

export interface StageTransition {
  stage: ValidationExecutionStage;
  timestamp: string;
}

export interface ValidationRunDto {
  runId: string;
  analysisId: string;
  projectId: string;
  repositoryUrl?: string | null;
  status: ValidationRunStatus;
  stage?: ValidationExecutionStage;
  goal: string;
  currentContextId?: string | null;
  timeoutSeconds: number | null;
  unlimitedTimeout: boolean;
  startedAt: string;
  lastActivityAt?: string | null;
  finishedAt: string | null;
  totalRepresentatives: number;
  completedRepresentatives: number;
  cancelledRepresentatives: number;
  cancellationRequested: boolean;
  latestLogLines?: string[];
  stageHistory?: StageTransition[];
  summary: ValidationSummaryDto;
  message: string | null;
}

export interface ValidationResponse {
  analysisId: string;
  projectId: string;
  validatedAt: string;
  summary: ValidationSummaryDto;
}

// ----------------------------------------------------------------------------
// Final Consolidated Report
// ----------------------------------------------------------------------------

export interface ProjectSummaryDto {
  name: string | null;
  description: string | null;
  repositoryUrl: string;
  owner: string | null;
  repository: string | null;
  defaultBranch: string | null;
  commitSha: string | null;
}

export interface DependencyGraphsSectionDto {
  beforeGraphs: ContextGraphDto[];
  afterGraphs: ContextGraphDto[];
}

export interface FinalAnalysisReportResponse {
  analysisId: string;
  projectId: string;
  generatedAt: string;
  overallStatus: OverallAnalysisStatus | string;
  project: ProjectSummaryDto;
  proposal: UpgradeProposal;
  upgradeOrigins: AppliedUpgradeModification[];
  dependencyGraphs: DependencyGraphsSectionDto;
  comparisons: ContextComparisonDto[];
  signatures: ImpactSignature[];
  reduction: ContextReductionResult;
  validationSummary: ValidationSummaryDto;
  diagnostics: DiscoveryDiagnostic[];
  knownLimitations: string[];
  recommendations: string[];
}

// ----------------------------------------------------------------------------
// Legacy Raw-Payload Endpoints (optional fallback/interop)
// ----------------------------------------------------------------------------

export interface LegacyProjectResponse {
  id: string;
  name: string;
  description: string | null;
  createdAt?: string;
  updatedAt?: string;
}

export interface LegacyGitHubRepositoryResponse {
  name: string;
  fullName?: string;
  owner?: string;
  defaultBranch?: string;
  url?: string;
  description?: string | null;
}
