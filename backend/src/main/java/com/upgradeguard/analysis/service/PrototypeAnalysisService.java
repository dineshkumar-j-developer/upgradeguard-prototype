package com.upgradeguard.analysis.service;

import com.upgradeguard.analysis.dto.AnalyzeProjectRequest;
import com.upgradeguard.analysis.dto.BuildContextDto;
import com.upgradeguard.analysis.dto.BuildContextsResponse;
import com.upgradeguard.analysis.dto.ComparisonResponse;
import com.upgradeguard.analysis.dto.ContextComparisonDto;
import com.upgradeguard.analysis.dto.ContextGraphDto;
import com.upgradeguard.analysis.dto.ContextGraphsResponse;
import com.upgradeguard.analysis.dto.FinalAnalysisReportResponse;
import com.upgradeguard.analysis.dto.GenerateContextsRequest;
import com.upgradeguard.analysis.dto.GroupsResponse;
import com.upgradeguard.analysis.dto.ParentPomInfoDto;
import com.upgradeguard.analysis.dto.ProfilesResponse;
import com.upgradeguard.analysis.dto.ProjectDiscoveryResponse;
import com.upgradeguard.analysis.dto.ResolveGraphsRequest;
import com.upgradeguard.analysis.dto.SignaturesResponse;
import com.upgradeguard.analysis.dto.SupportedEnvironmentDto;
import com.upgradeguard.analysis.dto.UpgradeAnalysisResponse;
import com.upgradeguard.analysis.dto.UpgradeProposalRequest;
import com.upgradeguard.analysis.dto.ValidationRequest;
import com.upgradeguard.analysis.dto.ValidationResponse;
import com.upgradeguard.analysis.dto.ValidationRunDto;
import com.upgradeguard.analysis.dto.ValidationSummaryDto;
import com.upgradeguard.analysis.pdf.PdfReportService;
import com.upgradeguard.analysis.pdf.PdfReportSource;
import com.upgradeguard.analysis.store.PrototypeAnalysisStore;
import com.upgradeguard.analysis.store.PrototypeAnalysisStore.ProjectAnalysisRecord;
import com.upgradeguard.analysis.store.PrototypeAnalysisStore.UpgradeAnalysisRecord;
import com.upgradeguard.analysis.store.PrototypeAnalysisStore.ValidationRunRecord;
import com.upgradeguard.common.exception.BadRequestException;
import com.upgradeguard.common.exception.ConflictException;
import com.upgradeguard.common.exception.ResourceNotFoundException;
import com.upgradeguard.common.exception.UnprocessableEntityException;
import com.upgradeguard.dependency.discovery.BuildContextGenerationRequest;
import com.upgradeguard.dependency.discovery.BuildContextGenerationResult;
import com.upgradeguard.dependency.discovery.BuildFileContent;
import com.upgradeguard.dependency.discovery.BuildTool;
import com.upgradeguard.dependency.discovery.DependencyDiscoveryResult;
import com.upgradeguard.dependency.discovery.DependencyDiscoveryService;
import com.upgradeguard.dependency.discovery.DetectedDependencyFile;
import com.upgradeguard.dependency.discovery.DiscoveryDiagnostic;
import com.upgradeguard.dependency.discovery.MavenBuildContext;
import com.upgradeguard.dependency.discovery.MavenBuildContextGenerator;
import com.upgradeguard.dependency.discovery.MavenEffectiveModelBuilder;
import com.upgradeguard.dependency.discovery.MavenProfileDefinition;
import com.upgradeguard.dependency.discovery.MavenProfileDiscovery;
import com.upgradeguard.dependency.discovery.SupportedEnvironment;
import com.upgradeguard.dependency.graph.ContextDependencyGraphResult;
import com.upgradeguard.dependency.graph.MavenDependencyGraphService;
import com.upgradeguard.dependency.graph.MavenResolverConfiguration;
import com.upgradeguard.dependency.reduction.ContextReductionResult;
import com.upgradeguard.dependency.reduction.ContextReductionService;
import com.upgradeguard.dependency.signature.ImpactSignature;
import com.upgradeguard.dependency.signature.ImpactSignatureGenerator;
import com.upgradeguard.dependency.upgrade.AppliedUpgradeModification;
import com.upgradeguard.dependency.upgrade.ContextUpgradeComparisonResult;
import com.upgradeguard.dependency.upgrade.DependencyGraphComparator;
import com.upgradeguard.dependency.upgrade.MavenUpgradeApplier;
import com.upgradeguard.dependency.upgrade.UpgradeAnalysisResult;
import com.upgradeguard.dependency.upgrade.UpgradeApplicationResult;
import com.upgradeguard.dependency.upgrade.UpgradeProposal;
import com.upgradeguard.dependency.validation.DockerCommandExecutor;
import com.upgradeguard.dependency.validation.MavenStageDetector;
import com.upgradeguard.dependency.validation.MavenValidationService;
import com.upgradeguard.dependency.validation.RepresentativeValidationResult;
import com.upgradeguard.dependency.validation.ValidationBuildOutcome;
import com.upgradeguard.dependency.validation.ValidationCancellationToken;
import com.upgradeguard.dependency.validation.ValidationExecutionStage;
import com.upgradeguard.dependency.validation.ValidationGoal;
import com.upgradeguard.dependency.validation.ValidationPolicy;
import com.upgradeguard.dependency.validation.ValidationRunStatus;
import com.upgradeguard.dependency.validation.ValidationStatus;
import com.upgradeguard.github.dto.RepositorySnapshot;
import com.upgradeguard.github.service.GitHubService;
import org.apache.maven.model.Model;
import org.apache.maven.model.Parent;
import org.apache.maven.model.io.xpp3.MavenXpp3Reader;
import org.codehaus.plexus.util.xml.pull.XmlPullParserException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.StringReader;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Coordinates the full UpgradeGuard REST workflow without duplicating domain
 * logic inside controllers.
 */
@Service
public class PrototypeAnalysisService {

    private final GitHubService gitHubService;
    private final DependencyDiscoveryService discoveryService;
    private final MavenEffectiveModelBuilder effectiveModelBuilder;
    private final MavenProfileDiscovery profileDiscovery;
    private final MavenBuildContextGenerator contextGenerator;
    private final MavenDependencyGraphService graphService;
    private final MavenUpgradeApplier upgradeApplier;
    private final DependencyGraphComparator graphComparator;
    private final ImpactSignatureGenerator signatureGenerator;
    private final ContextReductionService reductionService;
    private final PrototypeAnalysisStore store;
    private final AnalysisDtoMapper dtoMapper;
    private final MavenValidationService validationService;
    private final PdfReportService pdfReportService;
    private final Path defaultLocalRepository;
    private final ExecutorService validationExecutor = Executors.newCachedThreadPool(runnable -> {
        Thread thread = new Thread(runnable, "ug-validation-worker");
        thread.setDaemon(true);
        return thread;
    });

    public PrototypeAnalysisService(
            GitHubService gitHubService,
            DependencyDiscoveryService discoveryService,
            MavenEffectiveModelBuilder effectiveModelBuilder,
            MavenProfileDiscovery profileDiscovery,
            MavenBuildContextGenerator contextGenerator,
            MavenDependencyGraphService graphService,
            MavenUpgradeApplier upgradeApplier,
            DependencyGraphComparator graphComparator,
            ImpactSignatureGenerator signatureGenerator,
            ContextReductionService reductionService,
            PrototypeAnalysisStore store,
            AnalysisDtoMapper dtoMapper,
            MavenValidationService validationService,
            PdfReportService pdfReportService,
            @Value("${upgradeguard.resolver.local-repo:}") String configuredLocalRepo
    ) {
        this.gitHubService = gitHubService;
        this.discoveryService = discoveryService;
        this.effectiveModelBuilder = effectiveModelBuilder;
        this.profileDiscovery = profileDiscovery;
        this.contextGenerator = contextGenerator;
        this.graphService = graphService;
        this.upgradeApplier = upgradeApplier;
        this.graphComparator = graphComparator;
        this.signatureGenerator = signatureGenerator;
        this.reductionService = reductionService;
        this.store = store;
        this.dtoMapper = dtoMapper;
        this.validationService = validationService;
        this.pdfReportService = pdfReportService;
        this.defaultLocalRepository = (configuredLocalRepo == null || configuredLocalRepo.isBlank())
                ? Path.of(System.getProperty("java.io.tmpdir"), "upgradeguard-prototype-m2")
                : Path.of(configuredLocalRepo.trim());
    }

    public ProjectDiscoveryResponse analyzeRepository(AnalyzeProjectRequest request)
            throws IOException, InterruptedException {
        String repoUrl = request.repositoryUrl().trim();
        RepositorySnapshot snapshot = gitHubService.getRepositorySnapshot(repoUrl);
        List<DetectedDependencyFile> detectedFiles = discoveryService.discover(snapshot);
        List<BuildFileContent> buildFiles = discoveryService.discoverBuildFiles(repoUrl);

        boolean hasMavenPom = buildFiles.stream().anyMatch(f -> f.buildTool() == BuildTool.MAVEN);
        if (!hasMavenPom) {
            throw new UnprocessableEntityException(
                    "Repository does not contain any supported root/module Maven pom.xml files."
            );
        }

        DependencyDiscoveryResult discoveryResult = effectiveModelBuilder.buildWithDiagnostics(buildFiles);
        List<MavenProfileDefinition> profiles = profileDiscovery.discover(buildFiles);
        List<String> pomPaths = buildFiles.stream()
                .filter(f -> f.buildTool() == BuildTool.MAVEN)
                .map(BuildFileContent::filePath)
                .toList();
        List<ParentPomInfoDto> parentPoms = extractParentPoms(buildFiles);

        String projectId = UUID.randomUUID().toString();
        String name = (request.name() == null || request.name().isBlank())
                ? snapshot.owner() + "/" + snapshot.repository()
                : request.name().trim();

        ProjectDiscoveryResponse response = new ProjectDiscoveryResponse(
                projectId,
                name,
                request.description(),
                repoUrl,
                snapshot.owner(),
                snapshot.repository(),
                snapshot.defaultBranch(),
                snapshot.commitSha(),
                Instant.now(),
                detectedFiles,
                pomPaths,
                parentPoms,
                discoveryResult.dependencies(),
                discoveryResult.managedDependencies(),
                discoveryResult.importedBoms(),
                profiles,
                discoveryResult.diagnostics()
        );

        store.saveProject(new ProjectAnalysisRecord(projectId, snapshot, response, buildFiles, profiles));
        return response;
    }

    public ProjectDiscoveryResponse getDiscovery(String projectId) {
        return requireProject(projectId).discovery();
    }

    public ProfilesResponse getProfiles(String projectId) {
        ProjectAnalysisRecord record = requireProject(projectId);
        return new ProfilesResponse(projectId, record.profiles().size(), record.profiles());
    }

    public BuildContextsResponse generateContexts(String projectId, GenerateContextsRequest request) {
        ProjectAnalysisRecord record = requireProject(projectId);
        if (request == null || request.environments() == null || request.environments().isEmpty()) {
            throw new BadRequestException(
                    "An explicit supported-environment matrix with at least one environment is required."
            );
        }

        List<SupportedEnvironment> environments = new ArrayList<>(request.environments().size());
        for (int i = 0; i < request.environments().size(); i++) {
            SupportedEnvironmentDto dto = request.environments().get(i);
            if (dto == null) {
                throw new BadRequestException("Environment entry at index " + i + " must not be null.");
            }
            environments.add(new SupportedEnvironment(
                    dto.environmentId(),
                    dto.jdkVersion(),
                    dto.osName(),
                    dto.osFamily(),
                    dto.osArch(),
                    dto.osVersion(),
                    dto.systemProperties(),
                    dto.userProperties(),
                    dto.explicitlyActiveProfiles(),
                    dto.explicitlyInactiveProfiles(),
                    dto.origin()
            ));
        }

        BuildContextGenerationRequest genRequest = new BuildContextGenerationRequest(
                environments,
                request.globalActiveProfiles(),
                request.globalInactiveProfiles(),
                null
        );

        BuildContextGenerationResult genResult = contextGenerator.generate(record.profiles(), genRequest);
        record.setContextGenerationResult(genResult);

        return toBuildContextsResponse(projectId, genResult);
    }

    public BuildContextsResponse getContexts(String projectId) {
        ProjectAnalysisRecord record = requireProject(projectId);
        BuildContextGenerationResult result = record.contextGenerationResult();
        if (result == null) {
            throw new ConflictException(
                    "Build contexts have not been generated yet for project '" + projectId
                            + "'. Call POST /api/projects/" + projectId + "/contexts/generate first."
            );
        }
        return toBuildContextsResponse(projectId, result);
    }

    public ContextGraphsResponse resolveGraphs(String projectId, ResolveGraphsRequest request) {
        ProjectAnalysisRecord record = requireProject(projectId);
        List<MavenBuildContext> selectedContexts = selectContexts(
                record,
                request == null ? null : request.contextIds()
        );

        MavenResolverConfiguration resolverConfig = buildResolverConfig(
                request == null ? null : request.mavenCentralEnabled(),
                request == null ? null : request.allowPomRepositories(),
                request == null ? null : request.offline()
        );

        List<ContextDependencyGraphResult> graphs =
                graphService.resolveForContexts(record.buildFiles(), selectedContexts, resolverConfig);
        record.setLatestGraphs(graphs);

        List<ContextGraphDto> dtos = graphs.stream().map(dtoMapper::toContextGraphDto).toList();
        return new ContextGraphsResponse(projectId, dtos.size(), dtos);
    }

    public ContextGraphsResponse getGraphs(String projectId) {
        ProjectAnalysisRecord record = requireProject(projectId);
        List<ContextDependencyGraphResult> graphs = record.latestGraphs();
        if (graphs.isEmpty()) {
            throw new ConflictException(
                    "Dependency graphs have not been resolved yet for project '" + projectId
                            + "'. Call POST /api/projects/" + projectId + "/graphs first."
            );
        }
        List<ContextGraphDto> dtos = graphs.stream().map(dtoMapper::toContextGraphDto).toList();
        return new ContextGraphsResponse(projectId, dtos.size(), dtos);
    }

    public UpgradeAnalysisResponse runUpgradeAnalysis(String projectId, UpgradeProposalRequest request)
            throws IOException {
        ProjectAnalysisRecord record = requireProject(projectId);
        List<MavenBuildContext> selectedContexts = selectContexts(record, request.contextIds());

        UpgradeProposal proposal = new UpgradeProposal(
                request.groupId(),
                request.artifactId(),
                request.currentVersion(),
                request.proposedVersion(),
                request.type(),
                request.classifier()
        );

        MavenResolverConfiguration resolverConfig = buildResolverConfig(
                request.mavenCentralEnabled(),
                request.allowPomRepositories(),
                request.offline()
        );

        List<ContextDependencyGraphResult> beforeGraphs =
                graphService.resolveForContexts(record.buildFiles(), selectedContexts, resolverConfig);

        List<ContextDependencyGraphResult> afterGraphs = new ArrayList<>(selectedContexts.size());
        List<ContextUpgradeComparisonResult> comparisons = new ArrayList<>(selectedContexts.size());

        for (int i = 0; i < selectedContexts.size(); i++) {
            MavenBuildContext context = selectedContexts.get(i);
            ContextDependencyGraphResult beforeGraph = beforeGraphs.get(i);
            Set<String> activeProfiles = new LinkedHashSet<>(beforeGraph.activeProfileIds());

            UpgradeApplicationResult applied = upgradeApplier.apply(record.buildFiles(), proposal, activeProfiles);
            ContextDependencyGraphResult afterGraph =
                    graphService.resolveForContexts(applied.modifiedBuildFiles(), List.of(context), resolverConfig)
                            .get(0);

            afterGraphs.add(afterGraph);
            comparisons.add(graphComparator.compare(beforeGraph, afterGraph, applied.modifications()));
        }

        List<ImpactSignature> signatures = signatureGenerator.generateAll(comparisons);
        ContextReductionResult reduction = reductionService.reduce(signatures);

        UpgradeAnalysisResult rawResult = new UpgradeAnalysisResult(
                proposal,
                record.profiles(),
                record.contextGenerationResult(),
                beforeGraphs,
                afterGraphs,
                comparisons,
                signatures,
                reduction
        );

        Map<String, ContextDependencyGraphResult> beforeByCtx = new HashMap<>();
        for (ContextDependencyGraphResult g : beforeGraphs) {
            beforeByCtx.put(g.contextId(), g);
        }

        List<ContextComparisonDto> comparisonDtos = comparisons.stream()
                .map(c -> dtoMapper.toComparisonDto(c, beforeByCtx.get(c.contextId())))
                .toList();

        boolean anyGraphChanges = comparisons.stream().anyMatch(ContextUpgradeComparisonResult::hasGraphChanges);
        boolean anyPotentialConflicts = comparisons.stream().anyMatch(ContextUpgradeComparisonResult::hasPotentialConflicts);
        boolean anyFailures = comparisons.stream().anyMatch(ContextUpgradeComparisonResult::hasResolutionFailures);

        String analysisId = UUID.randomUUID().toString();
        Instant analyzedAt = Instant.now();

        UpgradeAnalysisResponse response = new UpgradeAnalysisResponse(
                analysisId,
                projectId,
                record.discovery().repositoryUrl(),
                analyzedAt,
                proposal,
                selectedContexts.size(),
                reduction.distinctSignatureCount(),
                reduction.reductionCount(),
                reduction.reductionPercentage(),
                anyGraphChanges,
                anyPotentialConflicts,
                anyFailures,
                comparisonDtos,
                signatures,
                reduction
        );

        store.saveAnalysis(new UpgradeAnalysisRecord(analysisId, projectId, analyzedAt, rawResult, response));
        return response;
    }

    public UpgradeAnalysisResponse getAnalysis(String analysisId) {
        return requireAnalysis(analysisId).response();
    }

    public ComparisonResponse getComparison(String analysisId) {
        UpgradeAnalysisRecord record = requireAnalysis(analysisId);
        return new ComparisonResponse(
                analysisId,
                record.projectId(),
                record.response().proposal(),
                record.response().comparisons()
        );
    }

    public SignaturesResponse getSignatures(String analysisId) {
        UpgradeAnalysisRecord record = requireAnalysis(analysisId);
        List<ImpactSignature> sigs = record.response().signatures();
        return new SignaturesResponse(
                analysisId,
                record.projectId(),
                sigs.size(),
                record.response().distinctSignatureCount(),
                sigs
        );
    }

    public GroupsResponse getGroups(String analysisId) {
        UpgradeAnalysisRecord record = requireAnalysis(analysisId);
        return new GroupsResponse(
                analysisId,
                record.projectId(),
                record.response().reduction()
        );
    }

    public ValidationResponse validateRepresentatives(String analysisId, ValidationRequest request) {
        UpgradeAnalysisRecord analysisRecord = requireAnalysis(analysisId);
        ProjectAnalysisRecord projectRecord = requireProject(analysisRecord.projectId());
        UpgradeAnalysisResult raw = analysisRecord.rawResult();

        ValidationGoal goal = request == null
                ? ValidationGoal.TEST
                : ValidationGoal.fromString(request.goal());
        ValidationPolicy policy = validationService.buildPolicy(
                goal,
                request == null ? null : request.timeoutSeconds(),
                request == null ? null : request.unlimitedTimeout(),
                request == null ? null : request.simulateWhenUnavailable(),
                request == null ? null : request.networkIsolated(),
                request == null ? null : request.memoryLimit(),
                request == null ? null : request.cpuLimit(),
                request == null ? null : request.mavenHeapMb(),
                request == null ? null : request.surefireForkHeapMb()
        );

        List<MavenBuildContext> contexts = raw.contextGenerationResult() == null
                ? List.of()
                : raw.contextGenerationResult().contexts();

        List<RepresentativeValidationResult> results = validationService.validateRepresentatives(
                projectRecord.buildFiles(),
                contexts,
                raw.proposal(),
                raw.reductionResult(),
                raw.comparisons(),
                policy,
                projectRecord.snapshot(),
                gitHubService::materializeSnapshotAtCommit
        );

        ValidationSummaryDto summary = buildValidationSummary(results);
        ValidationResponse response = new ValidationResponse(
                analysisId,
                analysisRecord.projectId(),
                Instant.now(),
                summary
        );
        analysisRecord.setValidationResponse(response);
        return response;
    }

    public ValidationRunDto startValidationRun(String analysisId, ValidationRequest request) {
        UpgradeAnalysisRecord analysisRecord = requireAnalysis(analysisId);
        ProjectAnalysisRecord projectRecord = requireProject(analysisRecord.projectId());
        UpgradeAnalysisResult raw = analysisRecord.rawResult();

        ValidationGoal goal = request == null
                ? ValidationGoal.TEST
                : ValidationGoal.fromString(request.goal());
        ValidationPolicy policy = validationService.buildPolicy(
                goal,
                request == null ? null : request.timeoutSeconds(),
                request == null ? null : request.unlimitedTimeout(),
                request == null ? null : request.simulateWhenUnavailable(),
                request == null ? null : request.networkIsolated(),
                request == null ? null : request.memoryLimit(),
                request == null ? null : request.cpuLimit(),
                request == null ? null : request.mavenHeapMb(),
                request == null ? null : request.surefireForkHeapMb()
        );

        List<MavenBuildContext> contexts = raw.contextGenerationResult() == null
                ? List.of()
                : raw.contextGenerationResult().contexts();

        String runId = UUID.randomUUID().toString();
        ValidationCancellationToken token = new ValidationCancellationToken(validationService::forceRemoveContainer);
        ValidationRunRecord runRecord = new ValidationRunRecord(
                runId,
                analysisId,
                analysisRecord.projectId(),
                analysisRecord.response().repositoryUrl(),
                policy.goal().mavenGoal(),
                policy.timeoutSeconds(),
                policy.unlimitedTimeout(),
                Instant.now(),
                raw.reductionResult().groups().size(),
                token
        );
        runRecord.setLatestDto(toValidationRunDto(runRecord));
        store.saveValidationRun(runRecord);

        validationExecutor.submit(() -> {
            runRecord.markRunning();
            runRecord.setLatestDto(toValidationRunDto(runRecord));
            try {
                DockerCommandExecutor.ExecutionListener liveListener = new DockerCommandExecutor.ExecutionListener() {
                    @Override
                    public void onLogLine(String line) {
                        runRecord.appendLogLine(line);
                        ValidationExecutionStage detected = MavenStageDetector.detectFromLine(line, runRecord.stage());
                        if (detected != runRecord.stage()) {
                            runRecord.updateStage(detected);
                        }
                    }

                    @Override
                    public void onActivity() {
                        runRecord.recordActivity();
                    }
                };

                List<RepresentativeValidationResult> results = validationService.validateRepresentatives(
                        projectRecord.buildFiles(),
                        contexts,
                        raw.proposal(),
                        raw.reductionResult(),
                        raw.comparisons(),
                        policy,
                        projectRecord.snapshot(),
                        gitHubService::materializeSnapshotAtCommit,
                        token,
                        contextId -> {
                            runRecord.setCurrentContextId(contextId);
                            runRecord.setLatestDto(toValidationRunDto(runRecord));
                        },
                        stage -> {
                            runRecord.updateStage(stage);
                            runRecord.setLatestDto(toValidationRunDto(runRecord));
                        },
                        liveListener,
                        partial -> {
                            runRecord.appendPartialResult(partial);
                            runRecord.setLatestDto(toValidationRunDto(runRecord));
                        }
                );
                runRecord.setCurrentContextId(null);
                runRecord.updateStage(ValidationExecutionStage.COMPLETED);

                ValidationSummaryDto summary = buildValidationSummary(results);
                ValidationRunStatus finalStatus = determineValidationRunStatus(summary, token.isCancelled());
                Instant finishedAt = Instant.now();
                String message = switch (finalStatus) {
                    case CANCELLED -> "Validation cancelled. Partial results and logs were preserved.";
                    case TIMEOUT -> "Validation timed out.";
                    case ERROR -> "Validation did not complete cleanly or encountered an error.";
                    case FAIL -> "Validation failed for one or more representative contexts.";
                    case PASS -> "Validation completed successfully.";
                    default -> "Validation finished.";
                };

                ValidationResponse response = new ValidationResponse(
                        analysisId,
                        analysisRecord.projectId(),
                        finishedAt,
                        summary
                );
                analysisRecord.setValidationResponse(response);

                ValidationRunDto finalDto = new ValidationRunDto(
                        runRecord.runId(),
                        runRecord.analysisId(),
                        runRecord.projectId(),
                        runRecord.repositoryUrl(),
                        finalStatus,
                        ValidationExecutionStage.COMPLETED,
                        runRecord.goal(),
                        null,
                        runRecord.timeoutSeconds(),
                        runRecord.unlimitedTimeout(),
                        runRecord.startedAt(),
                        runRecord.lastActivityAt(),
                        finishedAt,
                        runRecord.totalRepresentatives(),
                        results.size(),
                        summary.cancelledCount(),
                        runRecord.isCancellationRequested(),
                        runRecord.snapshotLatestLogLines(),
                        runRecord.snapshotStageHistory(),
                        summary,
                        message
                );
                runRecord.finish(finalStatus, finishedAt, message, finalDto);
            } catch (Exception e) {
                runRecord.setCurrentContextId(null);
                runRecord.updateStage(ValidationExecutionStage.COMPLETED);
                Instant finishedAt = Instant.now();
                List<RepresentativeValidationResult> partials = runRecord.snapshotPartialResults();
                ValidationSummaryDto summary = buildValidationSummary(partials);
                ValidationRunStatus finalStatus = token.isCancelled()
                        ? ValidationRunStatus.CANCELLED
                        : ValidationRunStatus.ERROR;
                String message = token.isCancelled()
                        ? "Validation cancelled."
                        : "Validation execution error: " + e.getMessage();
                ValidationRunDto finalDto = new ValidationRunDto(
                        runRecord.runId(),
                        runRecord.analysisId(),
                        runRecord.projectId(),
                        runRecord.repositoryUrl(),
                        finalStatus,
                        ValidationExecutionStage.COMPLETED,
                        runRecord.goal(),
                        null,
                        runRecord.timeoutSeconds(),
                        runRecord.unlimitedTimeout(),
                        runRecord.startedAt(),
                        runRecord.lastActivityAt(),
                        finishedAt,
                        runRecord.totalRepresentatives(),
                        partials.size(),
                        summary.cancelledCount(),
                        runRecord.isCancellationRequested(),
                        runRecord.snapshotLatestLogLines(),
                        runRecord.snapshotStageHistory(),
                        summary,
                        message
                );
                runRecord.finish(finalStatus, finishedAt, message, finalDto);
            }
        });

        return runRecord.latestDto();
    }

    public ValidationRunDto getValidationRun(String analysisId, String runId) {
        requireAnalysis(analysisId);
        ValidationRunRecord run = store.findValidationRun(runId)
                .filter(r -> r.analysisId().equals(analysisId))
                .orElseThrow(() -> new ResourceNotFoundException("Validation run not found: " + runId));
        return toValidationRunDto(run);
    }

    public Optional<ValidationRunDto> getLatestValidationRun(String analysisId) {
        requireAnalysis(analysisId);
        return store.findLatestValidationRun(analysisId).map(this::toValidationRunDto);
    }

    public List<ValidationRunDto> getActiveValidationRuns() {
        return store.findActiveValidationRuns().stream()
                .map(this::toValidationRunDto)
                .toList();
    }

    public ValidationRunDto cancelValidationRun(String analysisId, String runId) {
        requireAnalysis(analysisId);
        ValidationRunRecord run = store.findValidationRun(runId)
                .filter(r -> r.analysisId().equals(analysisId))
                .orElseThrow(() -> new ResourceNotFoundException("Validation run not found: " + runId));

        boolean requested = run.requestCancellation();
        if (requested) {
            run.cancellationToken().cancel();
            ValidationRunDto updated = toValidationRunDto(run);
            run.setLatestDto(updated);
            return updated;
        }
        return toValidationRunDto(run);
    }

    private ValidationRunDto toValidationRunDto(ValidationRunRecord run) {
        List<RepresentativeValidationResult> partials = run.snapshotPartialResults();
        ValidationSummaryDto summary = buildValidationSummary(partials);
        return new ValidationRunDto(
                run.runId(),
                run.analysisId(),
                run.projectId(),
                run.repositoryUrl(),
                run.status(),
                run.stage(),
                run.goal(),
                run.currentContextId(),
                run.timeoutSeconds(),
                run.unlimitedTimeout(),
                run.startedAt(),
                run.lastActivityAt(),
                run.finishedAt(),
                run.totalRepresentatives(),
                partials.size(),
                summary.cancelledCount(),
                run.isCancellationRequested(),
                run.snapshotLatestLogLines(),
                run.snapshotStageHistory(),
                summary,
                run.message()
        );
    }

    private ValidationRunStatus determineValidationRunStatus(ValidationSummaryDto summary, boolean cancelled) {
        if (cancelled || summary.cancelledCount() > 0) {
            return ValidationRunStatus.CANCELLED;
        }
        if (summary.timedOutCount() > 0) {
            return ValidationRunStatus.TIMEOUT;
        }
        if (summary.resourceExhaustedCount() > 0 || summary.errorCount() > 0) {
            return ValidationRunStatus.ERROR;
        }
        if (summary.failedCount() > 0) {
            return ValidationRunStatus.FAIL;
        }
        if (summary.actualCount() > 0 && summary.passedCount() == summary.actualCount() && summary.notPerformedCount() == 0) {
            return ValidationRunStatus.PASS;
        }
        return ValidationRunStatus.ERROR;
    }

    public FinalAnalysisReportResponse getReport(String analysisId) {
        UpgradeAnalysisRecord analysisRecord = requireAnalysis(analysisId);
        ProjectAnalysisRecord projectRecord = requireProject(analysisRecord.projectId());
        ProjectDiscoveryResponse discovery = projectRecord.discovery();
        UpgradeAnalysisResult raw = analysisRecord.rawResult();
        UpgradeAnalysisResponse analysisResp = analysisRecord.response();

        List<AppliedUpgradeModification> upgradeOrigins = new ArrayList<>();
        Set<String> seenModKeys = new LinkedHashSet<>();
        for (ContextUpgradeComparisonResult cmp : raw.comparisons()) {
            for (AppliedUpgradeModification mod : cmp.appliedModifications()) {
                String key = mod.sourceFile() + "|" + mod.originType() + "|" + mod.locationDetail();
                if (seenModKeys.add(key)) {
                    upgradeOrigins.add(mod);
                }
            }
        }

        List<ContextGraphDto> beforeGraphDtos = raw.beforeGraphs().stream()
                .map(dtoMapper::toContextGraphDto)
                .toList();
        List<ContextGraphDto> afterGraphDtos = raw.afterGraphs().stream()
                .map(dtoMapper::toContextGraphDto)
                .toList();

        ValidationSummaryDto validationSummary;
        if (analysisRecord.validationResponse() != null) {
            validationSummary = analysisRecord.validationResponse().summary();
        } else {
            // Validation has not been triggered yet: report NOT_PERFORMED explicitly for each representative.
            List<RepresentativeValidationResult> unvalidated = raw.reductionResult().groups().stream()
                    .map(group -> new RepresentativeValidationResult(
                            group.representativeContextId(),
                            group.groupId(),
                            group.signatureHash(),
                            group.memberContextIds(),
                            ValidationStatus.NOT_PERFORMED,
                            ValidationBuildOutcome.NOT_APPLICABLE,
                            null,
                            null,
                            null,
                            null,
                            null,
                            List.of(),
                            List.of(),
                            null,
                            null,
                            0L,
                            null,
                            false,
                            "",
                            "",
                            "Validation has not been triggered yet. Call POST /api/analysis/"
                                    + analysisId + "/validation.",
                            List.of()
                    ))
                    .toList();
            validationSummary = buildValidationSummary(unvalidated);
        }

        List<DiscoveryDiagnostic> allDiagnostics = collectAllDiagnostics(discovery, raw);
        String overallStatus = determineOverallStatus(analysisResp, validationSummary);
        List<String> knownLimitations = buildKnownLimitations(raw);
        List<String> recommendations = buildRecommendations(analysisResp, validationSummary);

        return new FinalAnalysisReportResponse(
                analysisId,
                analysisRecord.projectId(),
                Instant.now(),
                overallStatus,
                new FinalAnalysisReportResponse.ProjectSummaryDto(
                        discovery.name(),
                        discovery.description(),
                        discovery.repositoryUrl(),
                        discovery.owner(),
                        discovery.repository(),
                        discovery.defaultBranch(),
                        discovery.commitSha()
                ),
                raw.proposal(),
                upgradeOrigins,
                new FinalAnalysisReportResponse.DependencyGraphsSectionDto(beforeGraphDtos, afterGraphDtos),
                analysisResp.comparisons(),
                analysisResp.signatures(),
                analysisResp.reduction(),
                validationSummary,
                allDiagnostics,
                knownLimitations,
                recommendations
        );
    }

    public byte[] generateReportPdf(String analysisId) throws IOException {
        FinalAnalysisReportResponse report = getReport(analysisId);
        UpgradeAnalysisRecord analysisRecord = requireAnalysis(analysisId);
        ProjectAnalysisRecord projectRecord = requireProject(analysisRecord.projectId());

        List<MavenBuildContext> contexts = analysisRecord.rawResult().contextGenerationResult() == null
                ? List.of()
                : analysisRecord.rawResult().contextGenerationResult().contexts();

        PdfReportSource source = new PdfReportSource(report, projectRecord.discovery(), contexts);
        return pdfReportService.generatePdf(source);
    }

    private ValidationSummaryDto buildValidationSummary(List<RepresentativeValidationResult> results) {
        int actual = 0;
        int simulated = 0;
        int notPerformed = 0;
        int passed = 0;
        int failed = 0;
        int timedOut = 0;
        int resourceExhausted = 0;
        int cancelled = 0;
        int errors = 0;

        for (RepresentativeValidationResult r : results) {
            switch (r.validationStatus()) {
                case ACTUAL -> actual++;
                case SIMULATED -> simulated++;
                case NOT_PERFORMED -> notPerformed++;
            }
            switch (r.buildOutcome()) {
                case SUCCESS -> passed++;
                case FAILURE -> failed++;
                case TIMEOUT -> timedOut++;
                case RESOURCE_EXHAUSTED -> resourceExhausted++;
                case CANCELLED -> cancelled++;
                case ERROR -> errors++;
                case NOT_APPLICABLE -> {
                }
            }
        }

        return new ValidationSummaryDto(
                results.size(),
                actual,
                simulated,
                notPerformed,
                passed,
                failed,
                timedOut,
                resourceExhausted,
                cancelled,
                errors,
                results
        );
    }

    private List<DiscoveryDiagnostic> collectAllDiagnostics(
            ProjectDiscoveryResponse discovery,
            UpgradeAnalysisResult raw
    ) {
        List<DiscoveryDiagnostic> combined = new ArrayList<>(discovery.diagnostics());
        for (ContextDependencyGraphResult g : raw.beforeGraphs()) {
            combined.addAll(g.diagnostics());
        }
        for (ContextDependencyGraphResult g : raw.afterGraphs()) {
            combined.addAll(g.diagnostics());
        }
        return List.copyOf(combined);
    }

    private String determineOverallStatus(
            UpgradeAnalysisResponse analysisResp,
            ValidationSummaryDto validationSummary
    ) {
        if (validationSummary.failedCount() > 0
                || validationSummary.timedOutCount() > 0
                || validationSummary.errorCount() > 0) {
            return "VALIDATION_FAILED";
        }
        if (analysisResp.hasAnyResolutionFailures()) {
            return "INCOMPLETE_RESOLUTION";
        }
        if (validationSummary.cancelledCount() > 0
                || validationSummary.resourceExhaustedCount() > 0
                || analysisResp.hasAnyPotentialConflicts()
                || validationSummary.actualCount() == 0) {
            return "ATTENTION_REQUIRED";
        }
        return "READY_FOR_REVIEW";
    }

    private List<String> buildKnownLimitations(UpgradeAnalysisResult raw) {
        List<String> limitations = new ArrayList<>(raw.reductionResult().limitations());
        limitations.add("Dependency graph comparisons and mediation events do not verify Java source/API compatibility, bytecode linkage, or runtime behavior.");
        limitations.add("settings.xml mirrors, private repository credentials, and full repository source checkouts are not fetched from GitHub in this prototype.");
        return List.copyOf(limitations);
    }

    private List<String> buildRecommendations(
            UpgradeAnalysisResponse analysisResp,
            ValidationSummaryDto validationSummary
    ) {
        List<String> recommendations = new ArrayList<>();
        if (validationSummary.failedCount() > 0 || validationSummary.timedOutCount() > 0) {
            recommendations.add("Actual Maven validation failed or timed out for at least one representative context; inspect validation stdout/stderr before upgrading.");
        }
        if (validationSummary.resourceExhaustedCount() > 0) {
            recommendations.add("Validation hit container memory or JVM heap exhaustion (RESOURCE_EXHAUSTED). This does not indicate dependency incompatibility; increase container memoryLimit / mavenHeapMb / surefireForkHeapMb and rerun.");
        }
        if (analysisResp.hasAnyResolutionFailures()) {
            recommendations.add("One or more contexts experienced partial or failed dependency resolution; review unresolvedArtifacts and diagnostics.");
        }
        if (analysisResp.hasAnyPotentialConflicts()) {
            recommendations.add("Maven mediation conflicts were detected in the resolved graph; verify whether the winning version is compatible with callers.");
        }
        if (validationSummary.notPerformedCount() > 0) {
            recommendations.add("Validation was NOT_PERFORMED for " + validationSummary.notPerformedCount()
                    + " representative context(s); run isolated Docker validation or local CI checks before merging.");
        }
        if (validationSummary.simulatedCount() > 0) {
            recommendations.add("Simulated validation results are static-analysis estimates only and do not substitute for an actual Maven build.");
        }
        if (analysisResp.reductionCount() > 0) {
            recommendations.add("Context reduction narrowed " + analysisResp.contextCount() + " contexts to "
                    + analysisResp.reduction().representativeContextCount() + " representatives ("
                    + analysisResp.reductionPercentage() + "% reduction); remember that representative selection does not guarantee identical behavior across member contexts.");
        }
        if (recommendations.isEmpty()) {
            recommendations.add("No resolution failures or mediation conflicts were detected; review representative validation results and run full CI tests.");
        }
        return List.copyOf(recommendations);
    }

    public ProjectAnalysisRecord requireProject(String projectId) {
        return store.findProject(projectId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Project analysis session not found: " + projectId
                ));
    }

    public UpgradeAnalysisRecord requireAnalysis(String analysisId) {
        return store.findAnalysis(analysisId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Upgrade analysis not found: " + analysisId
                ));
    }

    private List<MavenBuildContext> selectContexts(
            ProjectAnalysisRecord record,
            List<String> requestedContextIds
    ) {
        BuildContextGenerationResult genResult = record.contextGenerationResult();
        if (genResult == null || genResult.contexts().isEmpty()) {
            throw new ConflictException(
                    "Build contexts have not been generated yet for project '" + record.projectId()
                            + "'. Call POST /api/projects/" + record.projectId() + "/contexts/generate first."
            );
        }

        if (requestedContextIds == null || requestedContextIds.isEmpty()) {
            return genResult.contexts();
        }

        Set<String> filter = new LinkedHashSet<>(requestedContextIds);
        List<MavenBuildContext> matched = genResult.contexts().stream()
                .filter(c -> filter.contains(c.contextId()))
                .toList();

        if (matched.isEmpty()) {
            throw new BadRequestException(
                    "None of the requested contextIds exist for project '" + record.projectId() + "'."
            );
        }
        return matched;
    }

    private MavenResolverConfiguration buildResolverConfig(
            Boolean mavenCentralEnabled,
            Boolean allowPomRepositories,
            Boolean offline
    ) {
        return new MavenResolverConfiguration(
                defaultLocalRepository,
                List.of(),
                mavenCentralEnabled == null || mavenCentralEnabled,
                allowPomRepositories == null || allowPomRepositories,
                false,
                offline != null && offline,
                10_000,
                20_000,
                50
        );
    }

    private BuildContextsResponse toBuildContextsResponse(
            String projectId,
            BuildContextGenerationResult result
    ) {
        List<BuildContextDto> dtos = result.contexts().stream()
                .map(dtoMapper::toBuildContextDto)
                .toList();
        return new BuildContextsResponse(
                projectId,
                dtos,
                result.activeProfileDefinitionsByContextId(),
                result.requestedEnvironmentCount(),
                result.uniqueContextCount(),
                result.duplicateCount(),
                result.notes()
        );
    }

    private List<ParentPomInfoDto> extractParentPoms(List<BuildFileContent> buildFiles) {
        List<ParentPomInfoDto> parents = new ArrayList<>();
        MavenXpp3Reader reader = new MavenXpp3Reader();

        for (BuildFileContent file : buildFiles) {
            if (file.buildTool() != BuildTool.MAVEN) {
                continue;
            }
            try {
                Model model = reader.read(new StringReader(file.content()));
                Parent parent = model.getParent();
                if (parent != null) {
                    parents.add(new ParentPomInfoDto(
                            file.filePath(),
                            parent.getGroupId(),
                            parent.getArtifactId(),
                            parent.getVersion(),
                            parent.getRelativePath()
                    ));
                }
            } catch (IOException | XmlPullParserException ignored) {
                // Parse diagnostics are already captured by MavenEffectiveModelBuilder.
            }
        }
        return parents;
    }
}
