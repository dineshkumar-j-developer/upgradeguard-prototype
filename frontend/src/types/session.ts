export interface RecentProject {
  projectId: string;
  name: string | null;
  repositoryUrl: string;
  owner: string | null;
  repository: string | null;
  commitSha: string | null;
  analyzedAt: string;
}

export interface RecentAnalysis {
  analysisId: string;
  projectId: string;
  repositoryUrl: string;
  groupId: string;
  artifactId: string;
  currentVersion: string | null;
  proposedVersion: string;
  analyzedAt: string;
}
