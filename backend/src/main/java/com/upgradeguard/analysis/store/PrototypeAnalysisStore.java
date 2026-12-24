package com.upgradeguard.analysis.store;

import com.upgradeguard.analysis.dto.ProjectDiscoveryResponse;
import com.upgradeguard.analysis.dto.UpgradeAnalysisResponse;
import com.upgradeguard.analysis.dto.ValidationResponse;
import com.upgradeguard.dependency.discovery.BuildContextGenerationResult;
import com.upgradeguard.dependency.discovery.BuildFileContent;
import com.upgradeguard.dependency.discovery.MavenProfileDefinition;
import com.upgradeguard.dependency.graph.ContextDependencyGraphResult;
import com.upgradeguard.dependency.upgrade.UpgradeAnalysisResult;
import com.upgradeguard.github.dto.RepositorySnapshot;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Thread-safe in-memory store for prototype analysis sessions.
 *
 * <p>Allows the complete discovery -> context generation -> graph resolution ->
 * upgrade analysis workflow to operate independently of PostgreSQL during
 * prototyping and demonstrations. State is ephemeral and cleared on restart.
 */
@Component
public class PrototypeAnalysisStore {

    private final Map<String, ProjectAnalysisRecord> projects = new ConcurrentHashMap<>();
    private final Map<String, UpgradeAnalysisRecord> analyses = new ConcurrentHashMap<>();

    public void saveProject(ProjectAnalysisRecord record) {
        projects.put(record.projectId(), record);
    }

    public Optional<ProjectAnalysisRecord> findProject(String projectId) {
        return Optional.ofNullable(projects.get(projectId));
    }

    public void saveAnalysis(UpgradeAnalysisRecord record) {
        analyses.put(record.analysisId(), record);
    }

    public Optional<UpgradeAnalysisRecord> findAnalysis(String analysisId) {
        return Optional.ofNullable(analyses.get(analysisId));
    }

    public static final class ProjectAnalysisRecord {
        private final String projectId;
        private final RepositorySnapshot snapshot;
        private final ProjectDiscoveryResponse discovery;
        private final List<BuildFileContent> buildFiles;
        private final List<MavenProfileDefinition> profiles;
        private volatile BuildContextGenerationResult contextGenerationResult;
        private volatile List<ContextDependencyGraphResult> latestGraphs = List.of();

        public ProjectAnalysisRecord(
                String projectId,
                RepositorySnapshot snapshot,
                ProjectDiscoveryResponse discovery,
                List<BuildFileContent> buildFiles,
                List<MavenProfileDefinition> profiles
        ) {
            this.projectId = projectId;
            this.snapshot = snapshot;
            this.discovery = discovery;
            this.buildFiles = List.copyOf(buildFiles);
            this.profiles = List.copyOf(profiles);
        }

        public String projectId() {
            return projectId;
        }

        public RepositorySnapshot snapshot() {
            return snapshot;
        }

        public ProjectDiscoveryResponse discovery() {
            return discovery;
        }

        public List<BuildFileContent> buildFiles() {
            return buildFiles;
        }

        public List<MavenProfileDefinition> profiles() {
            return profiles;
        }

        public BuildContextGenerationResult contextGenerationResult() {
            return contextGenerationResult;
        }

        public void setContextGenerationResult(BuildContextGenerationResult result) {
            this.contextGenerationResult = result;
        }

        public List<ContextDependencyGraphResult> latestGraphs() {
            return latestGraphs;
        }

        public void setLatestGraphs(List<ContextDependencyGraphResult> graphs) {
            this.latestGraphs = graphs == null ? List.of() : List.copyOf(graphs);
        }
    }

    public static final class UpgradeAnalysisRecord {
        private final String analysisId;
        private final String projectId;
        private final Instant analyzedAt;
        private final UpgradeAnalysisResult rawResult;
        private final UpgradeAnalysisResponse response;
        private volatile ValidationResponse validationResponse;

        public UpgradeAnalysisRecord(
                String analysisId,
                String projectId,
                Instant analyzedAt,
                UpgradeAnalysisResult rawResult,
                UpgradeAnalysisResponse response
        ) {
            this.analysisId = analysisId;
            this.projectId = projectId;
            this.analyzedAt = analyzedAt;
            this.rawResult = rawResult;
            this.response = response;
        }

        public String analysisId() {
            return analysisId;
        }

        public String projectId() {
            return projectId;
        }

        public Instant analyzedAt() {
            return analyzedAt;
        }

        public UpgradeAnalysisResult rawResult() {
            return rawResult;
        }

        public UpgradeAnalysisResponse response() {
            return response;
        }

        public ValidationResponse validationResponse() {
            return validationResponse;
        }

        public void setValidationResponse(ValidationResponse validationResponse) {
            this.validationResponse = validationResponse;
        }
    }
}
