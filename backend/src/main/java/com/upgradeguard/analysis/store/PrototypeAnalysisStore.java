package com.upgradeguard.analysis.store;

import com.upgradeguard.analysis.dto.ProjectDiscoveryResponse;
import com.upgradeguard.analysis.dto.UpgradeAnalysisResponse;
import com.upgradeguard.analysis.dto.ValidationResponse;
import com.upgradeguard.analysis.dto.ValidationRunDto;
import com.upgradeguard.dependency.discovery.BuildContextGenerationResult;
import com.upgradeguard.dependency.discovery.BuildFileContent;
import com.upgradeguard.dependency.discovery.MavenProfileDefinition;
import com.upgradeguard.dependency.graph.ContextDependencyGraphResult;
import com.upgradeguard.dependency.upgrade.UpgradeAnalysisResult;
import com.upgradeguard.dependency.validation.RepresentativeValidationResult;
import com.upgradeguard.dependency.validation.StageTransition;
import com.upgradeguard.dependency.validation.ValidationCancellationToken;
import com.upgradeguard.dependency.validation.ValidationExecutionStage;
import com.upgradeguard.dependency.validation.ValidationRunStatus;
import com.upgradeguard.github.dto.RepositorySnapshot;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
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
    private final Map<String, ValidationRunRecord> validationRuns = new ConcurrentHashMap<>();
    private final Map<String, String> latestValidationRunByAnalysis = new ConcurrentHashMap<>();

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

    public void saveValidationRun(ValidationRunRecord record) {
        validationRuns.put(record.runId(), record);
        latestValidationRunByAnalysis.put(record.analysisId(), record.runId());
    }

    public Optional<ValidationRunRecord> findValidationRun(String runId) {
        return Optional.ofNullable(validationRuns.get(runId));
    }

    public Optional<ValidationRunRecord> findLatestValidationRun(String analysisId) {
        String runId = latestValidationRunByAnalysis.get(analysisId);
        return runId == null ? Optional.empty() : findValidationRun(runId);
    }

    public List<ValidationRunRecord> findActiveValidationRuns() {
        List<ValidationRunRecord> active = new ArrayList<>();
        for (ValidationRunRecord record : validationRuns.values()) {
            if (record.status().isActive()) {
                active.add(record);
            }
        }
        return List.copyOf(active);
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

    public static final class ValidationRunRecord {
        private final String runId;
        private final String analysisId;
        private final String projectId;
        private final String repositoryUrl;
        private final String goal;
        private final Integer timeoutSeconds;
        private final boolean unlimitedTimeout;
        private final Instant startedAt;
        private final int totalRepresentatives;
        private final ValidationCancellationToken cancellationToken;
        private final List<RepresentativeValidationResult> partialResults = new ArrayList<>();
        private final List<StageTransition> stageHistory = new ArrayList<>();
        private final Deque<String> latestLogLines = new ArrayDeque<>();
        private static final int MAX_LIVE_LOG_LINES = 30;

        private volatile ValidationRunStatus status;
        private volatile ValidationExecutionStage stage;
        private volatile String currentContextId;
        private volatile Instant lastActivityAt;
        private volatile Instant finishedAt;
        private volatile boolean cancellationRequested;
        private volatile String message;
        private volatile ValidationRunDto latestDto;

        public ValidationRunRecord(
                String runId,
                String analysisId,
                String projectId,
                String repositoryUrl,
                String goal,
                Integer timeoutSeconds,
                boolean unlimitedTimeout,
                Instant startedAt,
                int totalRepresentatives,
                ValidationCancellationToken cancellationToken
        ) {
            this.runId = runId;
            this.analysisId = analysisId;
            this.projectId = projectId;
            this.repositoryUrl = repositoryUrl;
            this.goal = goal;
            this.timeoutSeconds = timeoutSeconds;
            this.unlimitedTimeout = unlimitedTimeout;
            this.startedAt = startedAt;
            this.lastActivityAt = startedAt;
            this.totalRepresentatives = totalRepresentatives;
            this.cancellationToken = cancellationToken;
            this.status = ValidationRunStatus.QUEUED;
            this.stage = ValidationExecutionStage.QUEUED;
            this.stageHistory.add(new StageTransition(ValidationExecutionStage.QUEUED, startedAt));
            this.message = "Validation run queued.";
        }

        public synchronized ValidationExecutionStage stage() {
            return stage;
        }

        public synchronized void updateStage(ValidationExecutionStage newStage) {
            if (newStage == null || newStage == this.stage) {
                return;
            }
            Instant now = Instant.now();
            this.stage = newStage;
            this.lastActivityAt = now;
            this.stageHistory.add(new StageTransition(newStage, now));
        }

        public synchronized void recordActivity() {
            this.lastActivityAt = Instant.now();
        }

        public synchronized void appendLogLine(String line) {
            if (line == null || line.isBlank()) {
                return;
            }
            this.lastActivityAt = Instant.now();
            if (latestLogLines.size() >= MAX_LIVE_LOG_LINES) {
                latestLogLines.removeFirst();
            }
            latestLogLines.addLast(line);
        }

        public synchronized Instant lastActivityAt() {
            return lastActivityAt;
        }

        public synchronized List<String> snapshotLatestLogLines() {
            return List.copyOf(latestLogLines);
        }

        public synchronized List<StageTransition> snapshotStageHistory() {
            return List.copyOf(stageHistory);
        }

        public String repositoryUrl() {
            return repositoryUrl;
        }

        public synchronized String currentContextId() {
            return currentContextId;
        }

        public synchronized void setCurrentContextId(String currentContextId) {
            this.currentContextId = currentContextId;
        }

        public String runId() {
            return runId;
        }

        public String analysisId() {
            return analysisId;
        }

        public String projectId() {
            return projectId;
        }

        public String goal() {
            return goal;
        }

        public Integer timeoutSeconds() {
            return timeoutSeconds;
        }

        public boolean unlimitedTimeout() {
            return unlimitedTimeout;
        }

        public Instant startedAt() {
            return startedAt;
        }

        public int totalRepresentatives() {
            return totalRepresentatives;
        }

        public ValidationCancellationToken cancellationToken() {
            return cancellationToken;
        }

        public synchronized ValidationRunStatus status() {
            return status;
        }

        public synchronized void markRunning() {
            if (status == ValidationRunStatus.QUEUED) {
                status = ValidationRunStatus.RUNNING;
                message = "Validation in progress.";
            }
        }

        public synchronized boolean requestCancellation() {
            if (status.isTerminal()) {
                return false;
            }
            cancellationRequested = true;
            if (status != ValidationRunStatus.CANCELLATION_REQUESTED) {
                status = ValidationRunStatus.CANCELLATION_REQUESTED;
                message = "Cancellation requested. Stopping active containers and pending contexts.";
            }
            return true;
        }

        public synchronized boolean isCancellationRequested() {
            return cancellationRequested || cancellationToken.isCancelled();
        }

        public synchronized void appendPartialResult(RepresentativeValidationResult result) {
            partialResults.add(result);
        }

        public synchronized List<RepresentativeValidationResult> snapshotPartialResults() {
            return List.copyOf(partialResults);
        }

        public synchronized void finish(ValidationRunStatus finalStatus, Instant finishedAt, String message, ValidationRunDto dto) {
            this.status = finalStatus;
            this.finishedAt = finishedAt;
            this.message = message;
            this.latestDto = dto;
        }

        public synchronized Instant finishedAt() {
            return finishedAt;
        }

        public synchronized String message() {
            return message;
        }

        public synchronized ValidationRunDto latestDto() {
            return latestDto;
        }

        public synchronized void setLatestDto(ValidationRunDto dto) {
            this.latestDto = dto;
        }
    }
}
