package com.upgradeguard.dependency.validation;

import com.upgradeguard.dependency.discovery.BuildFileContent;
import com.upgradeguard.dependency.discovery.BuildTool;
import com.upgradeguard.dependency.discovery.MavenBuildContext;
import com.upgradeguard.dependency.reduction.ContextGroup;
import com.upgradeguard.dependency.reduction.ContextReductionResult;
import com.upgradeguard.dependency.upgrade.ContextUpgradeComparisonResult;
import com.upgradeguard.dependency.upgrade.MavenUpgradeApplier;
import com.upgradeguard.dependency.upgrade.UpgradeApplicationResult;
import com.upgradeguard.dependency.upgrade.UpgradeProposal;
import com.upgradeguard.github.dto.RepositorySnapshot;
import org.apache.maven.model.Model;
import org.apache.maven.model.io.xpp3.MavenXpp3Reader;
import org.codehaus.plexus.util.xml.pull.XmlPullParserException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.StringReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Validates representative build contexts using isolated Docker-based Maven
 * execution against a complete, verified repository snapshot and strictly
 * distinguishes {@link ValidationStatus#ACTUAL}, {@link ValidationStatus#SIMULATED},
 * and {@link ValidationStatus#NOT_PERFORMED}.
 */
@Service
public class MavenValidationService {

    @FunctionalInterface
    public interface SnapshotMaterializer {
        Path materialize(RepositorySnapshot snapshot, Path targetDirectory)
                throws IOException, InterruptedException;
    }

    private static final String DEFAULT_MAVEN_VERSION = "3.9.11";
    private static final Pattern SAFE_TOKEN_PATTERN = Pattern.compile("[A-Za-z0-9_.+-]+");
    private static final Pattern MAJOR_JDK_PATTERN = Pattern.compile("^(?:1\\.)?(\\d+)");

    private static final List<String> REPRESENTATIVE_LIMITATIONS = List.of(
            "Representative-context validation is a cost-reduction selection strategy; passing validation for a representative does not prove every member context in its group will pass.",
            "Docker isolation restricts host filesystem, capability, CPU, memory, and optionally network access, but containerization is not an absolute security boundary against malicious build plugins."
    );

    private final DockerCommandExecutor dockerExecutor;
    private final MavenUpgradeApplier upgradeApplier;
    private final boolean defaultEnabled;
    private final boolean defaultDockerEnabled;
    private final String defaultMemoryLimit;
    private final String defaultCpuLimit;

    @Autowired
    public MavenValidationService(
            DockerCommandExecutor dockerExecutor,
            MavenUpgradeApplier upgradeApplier,
            @Value("${upgradeguard.validation.enabled:true}") boolean defaultEnabled,
            @Value("${upgradeguard.validation.docker-enabled:true}") boolean defaultDockerEnabled,
            @Value("${upgradeguard.validation.memory-limit:3072m}") String defaultMemoryLimit,
            @Value("${upgradeguard.validation.cpu-limit:2.0}") String defaultCpuLimit
    ) {
        this.dockerExecutor = Objects.requireNonNull(dockerExecutor);
        this.upgradeApplier = Objects.requireNonNull(upgradeApplier);
        this.defaultEnabled = defaultEnabled;
        this.defaultDockerEnabled = defaultDockerEnabled;
        this.defaultMemoryLimit = defaultMemoryLimit;
        this.defaultCpuLimit = defaultCpuLimit;
    }

    public void forceRemoveContainer(String containerName) {
        dockerExecutor.forceRemoveContainer(containerName);
    }

    public ValidationPolicy buildPolicy(
            ValidationGoal goal,
            Integer timeoutSeconds,
            Boolean simulateWhenUnavailable,
            Boolean networkIsolated
    ) {
        return buildPolicy(goal, timeoutSeconds, false, simulateWhenUnavailable, networkIsolated);
    }

    public ValidationPolicy buildPolicy(
            ValidationGoal goal,
            Integer timeoutSeconds,
            Boolean unlimitedTimeout,
            Boolean simulateWhenUnavailable,
            Boolean networkIsolated
    ) {
        return buildPolicy(
                goal,
                timeoutSeconds,
                unlimitedTimeout,
                simulateWhenUnavailable,
                networkIsolated,
                null,
                null,
                null,
                null
        );
    }

    public ValidationPolicy buildPolicy(
            ValidationGoal goal,
            Integer timeoutSeconds,
            Boolean unlimitedTimeout,
            Boolean simulateWhenUnavailable,
            Boolean networkIsolated,
            String memoryLimit,
            String cpuLimit,
            Integer mavenHeapMb,
            Integer surefireForkHeapMb
    ) {
        boolean isUnlimited = Boolean.TRUE.equals(unlimitedTimeout);
        Integer effectiveTimeout;
        if (isUnlimited) {
            effectiveTimeout = null;
        } else if (timeoutSeconds != null) {
            effectiveTimeout = timeoutSeconds;
        } else {
            effectiveTimeout = ValidationPolicy.DEFAULT_TIMEOUT_SECONDS;
        }
        String effectiveMemoryLimit = (memoryLimit == null || memoryLimit.isBlank())
                ? defaultMemoryLimit
                : memoryLimit.trim();
        String effectiveCpuLimit = (cpuLimit == null || cpuLimit.isBlank())
                ? defaultCpuLimit
                : cpuLimit.trim();
        if (mavenHeapMb == null && surefireForkHeapMb == null) {
            return new ValidationPolicy(
                    defaultEnabled,
                    defaultDockerEnabled,
                    simulateWhenUnavailable != null && simulateWhenUnavailable,
                    goal == null ? ValidationGoal.TEST : goal,
                    effectiveTimeout,
                    effectiveMemoryLimit,
                    effectiveCpuLimit,
                    networkIsolated == null || networkIsolated
            );
        }
        return new ValidationPolicy(
                defaultEnabled,
                defaultDockerEnabled,
                simulateWhenUnavailable != null && simulateWhenUnavailable,
                goal == null ? ValidationGoal.TEST : goal,
                effectiveTimeout,
                effectiveMemoryLimit,
                effectiveCpuLimit,
                networkIsolated == null || networkIsolated,
                mavenHeapMb == null ? ValidationPolicy.DEFAULT_MAVEN_HEAP_MB : mavenHeapMb,
                surefireForkHeapMb == null ? ValidationPolicy.DEFAULT_SUREFIRE_FORK_HEAP_MB : surefireForkHeapMb
        );
    }

    public List<RepresentativeValidationResult> validateRepresentatives(
            List<BuildFileContent> originalBuildFiles,
            List<MavenBuildContext> contexts,
            UpgradeProposal proposal,
            ContextReductionResult reductionResult,
            List<ContextUpgradeComparisonResult> comparisons,
            ValidationPolicy policy
    ) {
        return validateRepresentatives(
                originalBuildFiles,
                contexts,
                proposal,
                reductionResult,
                comparisons,
                policy,
                null,
                null
        );
    }

    public List<RepresentativeValidationResult> validateRepresentatives(
            List<BuildFileContent> originalBuildFiles,
            List<MavenBuildContext> contexts,
            UpgradeProposal proposal,
            ContextReductionResult reductionResult,
            List<ContextUpgradeComparisonResult> comparisons,
            ValidationPolicy policy,
            RepositorySnapshot repositorySnapshot,
            SnapshotMaterializer snapshotMaterializer
    ) {
        return validateRepresentatives(
                originalBuildFiles,
                contexts,
                proposal,
                reductionResult,
                comparisons,
                policy,
                repositorySnapshot,
                snapshotMaterializer,
                null,
                null
        );
    }

    public List<RepresentativeValidationResult> validateRepresentatives(
            List<BuildFileContent> originalBuildFiles,
            List<MavenBuildContext> contexts,
            UpgradeProposal proposal,
            ContextReductionResult reductionResult,
            List<ContextUpgradeComparisonResult> comparisons,
            ValidationPolicy policy,
            RepositorySnapshot repositorySnapshot,
            SnapshotMaterializer snapshotMaterializer,
            ValidationCancellationToken cancellationToken,
            Consumer<RepresentativeValidationResult> onResult
    ) {
        return validateRepresentatives(
                originalBuildFiles,
                contexts,
                proposal,
                reductionResult,
                comparisons,
                policy,
                repositorySnapshot,
                snapshotMaterializer,
                cancellationToken,
                null,
                onResult
        );
    }

    public List<RepresentativeValidationResult> validateRepresentatives(
            List<BuildFileContent> originalBuildFiles,
            List<MavenBuildContext> contexts,
            UpgradeProposal proposal,
            ContextReductionResult reductionResult,
            List<ContextUpgradeComparisonResult> comparisons,
            ValidationPolicy policy,
            RepositorySnapshot repositorySnapshot,
            SnapshotMaterializer snapshotMaterializer,
            ValidationCancellationToken cancellationToken,
            Consumer<String> onContextStart,
            Consumer<RepresentativeValidationResult> onResult
    ) {
        return validateRepresentatives(
                originalBuildFiles,
                contexts,
                proposal,
                reductionResult,
                comparisons,
                policy,
                repositorySnapshot,
                snapshotMaterializer,
                cancellationToken,
                onContextStart,
                null,
                null,
                onResult
        );
    }

    public List<RepresentativeValidationResult> validateRepresentatives(
            List<BuildFileContent> originalBuildFiles,
            List<MavenBuildContext> contexts,
            UpgradeProposal proposal,
            ContextReductionResult reductionResult,
            List<ContextUpgradeComparisonResult> comparisons,
            ValidationPolicy policy,
            RepositorySnapshot repositorySnapshot,
            SnapshotMaterializer snapshotMaterializer,
            ValidationCancellationToken cancellationToken,
            Consumer<String> onContextStart,
            Consumer<ValidationExecutionStage> onStageChange,
            DockerCommandExecutor.ExecutionListener executionListener,
            Consumer<RepresentativeValidationResult> onResult
    ) {
        Objects.requireNonNull(originalBuildFiles, "originalBuildFiles must not be null");
        Objects.requireNonNull(contexts, "contexts must not be null");
        Objects.requireNonNull(proposal, "proposal must not be null");
        Objects.requireNonNull(reductionResult, "reductionResult must not be null");
        Objects.requireNonNull(policy, "policy must not be null");

        Map<String, MavenBuildContext> contextById = new LinkedHashMap<>();
        for (MavenBuildContext ctx : contexts) {
            contextById.put(ctx.contextId(), ctx);
        }

        Map<String, ContextUpgradeComparisonResult> comparisonById = new LinkedHashMap<>();
        if (comparisons != null) {
            for (ContextUpgradeComparisonResult cmp : comparisons) {
                comparisonById.put(cmp.contextId(), cmp);
            }
        }

        boolean dockerReady = (cancellationToken == null || !cancellationToken.isCancelled())
                && policy.enabled()
                && policy.dockerEnabled()
                && dockerExecutor.isDockerAvailable();

        List<RepresentativeValidationResult> results = new ArrayList<>();
        for (ContextGroup group : reductionResult.groups()) {
            String repId = group.representativeContextId();
            if (onContextStart != null) {
                onContextStart.accept(repId);
            }
            MavenBuildContext context = contextById.get(repId);
            RepresentativeValidationResult result;
            if (cancellationToken != null && cancellationToken.isCancelled()) {
                result = cancelledResult(
                        repId,
                        group,
                        context,
                        policy,
                        Instant.now(),
                        null,
                        "",
                        "",
                        "Validation cancelled before this context started."
                );
            } else if (context == null) {
                result = notPerformedResult(
                        repId,
                        group,
                        null,
                        policy,
                        "Representative context definition not found for contextId=" + repId,
                        List.of()
                );
            } else {
                result = validateSingleRepresentative(
                        originalBuildFiles,
                        context,
                        group,
                        proposal,
                        comparisonById.get(repId),
                        policy,
                        dockerReady,
                        repositorySnapshot,
                        snapshotMaterializer,
                        cancellationToken,
                        onStageChange,
                        executionListener
                );
            }
            results.add(result);
            if (onResult != null) {
                onResult.accept(result);
            }
        }

        if (onStageChange != null) {
            onStageChange.accept(ValidationExecutionStage.COMPLETED);
        }
        return List.copyOf(results);
    }

    private RepresentativeValidationResult validateSingleRepresentative(
            List<BuildFileContent> originalBuildFiles,
            MavenBuildContext context,
            ContextGroup group,
            UpgradeProposal proposal,
            ContextUpgradeComparisonResult comparison,
            ValidationPolicy policy,
            boolean dockerReady,
            RepositorySnapshot repositorySnapshot,
            SnapshotMaterializer snapshotMaterializer,
            ValidationCancellationToken cancellationToken,
            Consumer<ValidationExecutionStage> onStageChange,
            DockerCommandExecutor.ExecutionListener executionListener
    ) {
        if (onStageChange != null) {
            onStageChange.accept(ValidationExecutionStage.PREPARING);
        }
        Instant startedAt = Instant.now();
        List<String> activeProfiles = context.activeProfiles().stream().sorted().toList();
        List<String> inactiveProfiles = context.deactivatedProfiles().stream().sorted().toList();

        if (!policy.enabled()) {
            return notPerformedResult(
                    context.contextId(),
                    group,
                    context,
                    policy,
                    "Validation is disabled by policy configuration.",
                    List.of()
            );
        }

        if (!dockerReady) {
            if (policy.simulateWhenUnavailable()) {
                return simulatedResult(context, group, comparison, policy, startedAt);
            }
            String reason = !policy.dockerEnabled()
                    ? "Docker execution is disabled by configuration; refusing host execution for untrusted builds."
                    : "Docker daemon is unavailable; refusing host execution for untrusted Maven builds.";
            return notPerformedResult(context.contextId(), group, context, policy, reason, List.of());
        }

        try {
            validateSafeIdentifiers(activeProfiles, "active profile");
            validateSafeIdentifiers(inactiveProfiles, "inactive profile");
            validateSafeProperties(context.userProperties());
        } catch (IllegalArgumentException e) {
            return notPerformedResult(
                    context.contextId(),
                    group,
                    context,
                    policy,
                    "Unsafe characters in context parameters: " + e.getMessage(),
                    List.of()
            );
        }

        Path isolatedWorkspace = null;
        try {
            if (onStageChange != null) {
                onStageChange.accept(ValidationExecutionStage.SOURCE_PREPARATION);
            }
            isolatedWorkspace = Files.createTempDirectory("upgradeguard-val-");

            String snapshotProvenance;
            if (context.projectDirectory() != null && Files.isDirectory(context.projectDirectory())) {
                copyProjectSnapshotSafely(context.projectDirectory(), isolatedWorkspace);
                snapshotProvenance = "Local project directory copy";
            } else if (repositorySnapshot != null && snapshotMaterializer != null) {
                if (repositorySnapshot.commitSha() == null || repositorySnapshot.commitSha().isBlank()) {
                    return notPerformedResult(
                            context.contextId(),
                            group,
                            context,
                            policy,
                            "Incomplete repository snapshot: missing pinned commit SHA.",
                            List.of()
                    );
                }
                snapshotMaterializer.materialize(repositorySnapshot, isolatedWorkspace);
                snapshotProvenance = "GitHub archive pinned at commit " + repositorySnapshot.commitSha();
            } else {
                return notPerformedResult(
                        context.contextId(),
                        group,
                        context,
                        policy,
                        "Complete repository source snapshot is unavailable; refusing POM-only validation.",
                        List.of()
                );
            }

            // Apply the proposed upgrade to the isolated workspace POMs before completeness check & execution.
            Set<String> activeSet = new LinkedHashSet<>(activeProfiles);
            UpgradeApplicationResult applied = upgradeApplier.apply(originalBuildFiles, proposal, activeSet);
            writeMavenPoms(applied.modifiedBuildFiles(), isolatedWorkspace);

            String completenessError = verifySnapshotCompleteness(
                    originalBuildFiles,
                    isolatedWorkspace,
                    policy.goal()
            );
            if (completenessError != null) {
                return notPerformedResult(
                        context.contextId(),
                        group,
                        context,
                        policy,
                        completenessError,
                        List.of()
                );
            }

            if (cancellationToken != null && cancellationToken.isCancelled()) {
                return cancelledResult(
                        context.contextId(),
                        group,
                        context,
                        policy,
                        startedAt,
                        null,
                        "",
                        "",
                        "Validation cancelled before Docker execution started."
                );
            }

            String image = selectDockerMavenImage(context.jdkVersion());
            String containerName = "ug-val-" + UUID.randomUUID().toString().substring(0, 12);
            List<String> mavenArgs = buildSafeMavenArgs(policy, activeProfiles, inactiveProfiles, context.userProperties());

            List<String> dockerArgs = buildDockerArgs(
                    containerName,
                    isolatedWorkspace,
                    image,
                    policy,
                    mavenArgs
            );

            if (onStageChange != null) {
                onStageChange.accept(ValidationExecutionStage.DOCKER_STARTING);
            }
            String displayCommand = "docker " + String.join(" ", sanitizeDockerArgsForDisplay(dockerArgs));
            DockerCommandExecutor.DockerExecutionOutput output =
                    dockerExecutor.run(containerName, dockerArgs, policy.timeoutSeconds(), cancellationToken, executionListener);

            if (onStageChange != null) {
                onStageChange.accept(ValidationExecutionStage.COLLECTING_RESULTS);
            }

            Instant finishedAt = Instant.now();
            long durationMs = Math.max(0L, finishedAt.toEpochMilli() - startedAt.toEpochMilli());

            ValidationBuildOutcome outcome;
            String reason;
            if (output.cancelled() || (cancellationToken != null && cancellationToken.isCancelled())) {
                outcome = ValidationBuildOutcome.CANCELLED;
                reason = "Maven validation was cancelled by user.";
            } else if (output.timedOut()) {
                outcome = ValidationBuildOutcome.TIMEOUT;
                reason = policy.unlimitedTimeout()
                        ? "Maven validation timed out."
                        : "Maven validation timed out after " + policy.timeoutSeconds() + " seconds.";
            } else if (output.exitCode() == 0) {
                outcome = ValidationBuildOutcome.SUCCESS;
                reason = "Isolated Docker Maven build succeeded (" + snapshotProvenance + ").";
            } else if (isResourceExhaustion(output.exitCode(), output.stdout(), output.stderr())) {
                outcome = ValidationBuildOutcome.RESOURCE_EXHAUSTED;
                reason = "Validation ran out of container memory or JVM heap space (exit code "
                        + output.exitCode() + ", container limit=" + policy.memoryLimit()
                        + ", MAVEN_OPTS=-Xmx" + policy.mavenHeapMb() + "m"
                        + ", surefire fork=-Xmx" + policy.surefireForkHeapMb() + "m). "
                        + "This is a resource exhaustion issue, not a dependency incompatibility or test assertion failure.";
            } else {
                outcome = ValidationBuildOutcome.FAILURE;
                reason = "Isolated Docker Maven build failed with exit code " + output.exitCode()
                        + " (" + snapshotProvenance + ").";
            }

            List<String> limitations = new ArrayList<>(REPRESENTATIVE_LIMITATIONS);
            limitations.add("Validated snapshot source: " + snapshotProvenance + ".");

            return new RepresentativeValidationResult(
                    context.contextId(),
                    group.groupId(),
                    group.signatureHash(),
                    group.memberContextIds(),
                    ValidationStatus.ACTUAL,
                    outcome,
                    policy.goal().mavenGoal(),
                    displayCommand,
                    context.jdkVersion(),
                    DEFAULT_MAVEN_VERSION,
                    context.osName(),
                    activeProfiles,
                    inactiveProfiles,
                    startedAt,
                    finishedAt,
                    durationMs,
                    output.exitCode(),
                    output.timedOut(),
                    sanitizeSecrets(output.stdout()),
                    sanitizeSecrets(output.stderr()),
                    reason,
                    limitations
            );
        } catch (IOException e) {
            Instant finishedAt = Instant.now();
            return new RepresentativeValidationResult(
                    context.contextId(),
                    group.groupId(),
                    group.signatureHash(),
                    group.memberContextIds(),
                    ValidationStatus.NOT_PERFORMED,
                    ValidationBuildOutcome.NOT_APPLICABLE,
                    policy.goal().mavenGoal(),
                    null,
                    context.jdkVersion(),
                    DEFAULT_MAVEN_VERSION,
                    context.osName(),
                    activeProfiles,
                    inactiveProfiles,
                    startedAt,
                    finishedAt,
                    Math.max(0L, finishedAt.toEpochMilli() - startedAt.toEpochMilli()),
                    null,
                    false,
                    "",
                    "",
                    "Unable to prepare or verify complete validation snapshot: " + sanitizeSecrets(e.getMessage()),
                    REPRESENTATIVE_LIMITATIONS
            );
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            if (cancellationToken != null && cancellationToken.isCancelled()) {
                return cancelledResult(
                        context.contextId(),
                        group,
                        context,
                        policy,
                        startedAt,
                        null,
                        "",
                        "",
                        "Validation cancelled while preparing or executing isolated container."
                );
            }
            return notPerformedResult(
                    context.contextId(),
                    group,
                    context,
                    policy,
                    "Validation interrupted while preparing or executing isolated container.",
                    List.of()
            );
        } finally {
            deleteQuietly(isolatedWorkspace);
        }
    }

    /**
     * Verifies that all expected Maven POMs are materialized and that non-{@code pom}
     * projects contain actual source/test files before running {@code compile},
     * {@code test}, or {@code verify}.
     */
    String verifySnapshotCompleteness(
            List<BuildFileContent> originalBuildFiles,
            Path workspace,
            ValidationGoal goal
    ) throws IOException {
        boolean hasNonPomPackagingModule = false;
        MavenXpp3Reader reader = new MavenXpp3Reader();

        for (BuildFileContent file : originalBuildFiles) {
            if (file.buildTool() != BuildTool.MAVEN) {
                continue;
            }
            Path rel = Path.of(file.filePath()).normalize();
            Path expectedPom = workspace.resolve(rel).normalize();
            if (!Files.isRegularFile(expectedPom)) {
                return "Incomplete repository snapshot: missing expected Maven POM '" + file.filePath() + "'.";
            }

            try {
                Model model = reader.read(new StringReader(file.content()));
                String packaging = model.getPackaging();
                if (packaging == null || !"pom".equalsIgnoreCase(packaging.trim())) {
                    hasNonPomPackagingModule = true;
                }
            } catch (XmlPullParserException e) {
                hasNonPomPackagingModule = true;
            }
        }

        if (goal == ValidationGoal.VALIDATE || !hasNonPomPackagingModule) {
            return null;
        }

        boolean hasSourceOrTestFiles;
        try (Stream<Path> walk = Files.walk(workspace)) {
            hasSourceOrTestFiles = walk
                    .filter(Files::isRegularFile)
                    .map(p -> workspace.relativize(p).toString().replace('\\', '/'))
                    .anyMatch(rel -> rel.startsWith("src/main/")
                            || rel.startsWith("src/test/")
                            || rel.contains("/src/main/")
                            || rel.contains("/src/test/"));
        }

        if (!hasSourceOrTestFiles) {
            return "Incomplete repository snapshot: no source or test files found under src/main or src/test "
                    + "for non-pom Maven project; refusing to report POM-only execution as source validation.";
        }

        return null;
    }

    private RepresentativeValidationResult simulatedResult(
            MavenBuildContext context,
            ContextGroup group,
            ContextUpgradeComparisonResult comparison,
            ValidationPolicy policy,
            Instant startedAt
    ) {
        Instant finishedAt = Instant.now();
        boolean hasFailures = comparison != null && comparison.hasResolutionFailures();
        boolean hasConflicts = comparison != null && comparison.hasPotentialConflicts();
        String simulationNote = hasFailures
                ? "SIMULATED from static dependency analysis: unresolved artifacts or resolution failures were detected."
                : hasConflicts
                ? "SIMULATED from static dependency analysis: potential mediation conflicts detected; no actual Maven build ran."
                : "SIMULATED from static dependency analysis: dependency graph resolved without resolution errors; no actual Maven build ran.";

        List<String> limitations = new ArrayList<>(REPRESENTATIVE_LIMITATIONS);
        limitations.add("SIMULATED result: Docker was unavailable and simulateWhenUnavailable=true was explicitly enabled. Static graph analysis does NOT verify compilation, test execution, or runtime compatibility.");

        return new RepresentativeValidationResult(
                context.contextId(),
                group.groupId(),
                group.signatureHash(),
                group.memberContextIds(),
                ValidationStatus.SIMULATED,
                ValidationBuildOutcome.NOT_APPLICABLE,
                policy.goal().mavenGoal(),
                "SIMULATED (no Maven command executed)",
                context.jdkVersion(),
                DEFAULT_MAVEN_VERSION,
                context.osName(),
                context.activeProfiles().stream().sorted().toList(),
                context.deactivatedProfiles().stream().sorted().toList(),
                startedAt,
                finishedAt,
                0L,
                null,
                false,
                "",
                "",
                simulationNote,
                limitations
        );
    }

    private RepresentativeValidationResult cancelledResult(
            String contextId,
            ContextGroup group,
            MavenBuildContext context,
            ValidationPolicy policy,
            Instant startedAt,
            String command,
            String stdout,
            String stderr,
            String reason
    ) {
        Instant finishedAt = Instant.now();
        return new RepresentativeValidationResult(
                contextId,
                group.groupId(),
                group.signatureHash(),
                group.memberContextIds(),
                ValidationStatus.NOT_PERFORMED,
                ValidationBuildOutcome.CANCELLED,
                policy.goal().mavenGoal(),
                command,
                context == null ? null : context.jdkVersion(),
                DEFAULT_MAVEN_VERSION,
                context == null ? null : context.osName(),
                context == null ? List.of() : context.activeProfiles().stream().sorted().toList(),
                context == null ? List.of() : context.deactivatedProfiles().stream().sorted().toList(),
                startedAt,
                finishedAt,
                Math.max(0L, finishedAt.toEpochMilli() - startedAt.toEpochMilli()),
                null,
                false,
                sanitizeSecrets(stdout),
                sanitizeSecrets(stderr),
                reason,
                REPRESENTATIVE_LIMITATIONS
        );
    }

    private RepresentativeValidationResult notPerformedResult(
            String contextId,
            ContextGroup group,
            MavenBuildContext context,
            ValidationPolicy policy,
            String reason,
            List<String> extraLimitations
    ) {
        Instant now = Instant.now();
        List<String> limitations = new ArrayList<>(REPRESENTATIVE_LIMITATIONS);
        limitations.addAll(extraLimitations);
        return new RepresentativeValidationResult(
                contextId,
                group.groupId(),
                group.signatureHash(),
                group.memberContextIds(),
                ValidationStatus.NOT_PERFORMED,
                ValidationBuildOutcome.NOT_APPLICABLE,
                policy.goal().mavenGoal(),
                null,
                context == null ? null : context.jdkVersion(),
                DEFAULT_MAVEN_VERSION,
                context == null ? null : context.osName(),
                context == null ? List.of() : context.activeProfiles().stream().sorted().toList(),
                context == null ? List.of() : context.deactivatedProfiles().stream().sorted().toList(),
                now,
                now,
                0L,
                null,
                false,
                "",
                "",
                reason,
                limitations
        );
    }

    private List<String> buildDockerArgs(
            String containerName,
            Path workspace,
            String image,
            ValidationPolicy policy,
            List<String> mavenArgs
    ) {
        List<String> args = new ArrayList<>();
        args.add("run");
        args.add("--rm");
        args.add("--name");
        args.add(containerName);
        args.add("--memory=" + policy.memoryLimit());
        args.add("--cpus=" + policy.cpuLimit());
        args.add("--security-opt=no-new-privileges");
        args.add("--cap-drop=ALL");
        args.add("--tmpfs");
        args.add("/root/.m2:rw,nosuid,size=1024m");
        args.add("-e");
        args.add("MAVEN_OPTS=-Xmx" + policy.mavenHeapMb() + "m");
        if (policy.networkIsolated()) {
            args.add("--network=none");
        }
        args.add("-v");
        args.add(workspace.toAbsolutePath().normalize() + ":/workspace");
        args.add("-w");
        args.add("/workspace");
        args.add(image);
        args.addAll(mavenArgs);
        return args;
    }

    private List<String> buildSafeMavenArgs(
            ValidationPolicy policy,
            List<String> activeProfiles,
            List<String> inactiveProfiles,
            Map<String, String> userProperties
    ) {
        List<String> args = new ArrayList<>();
        args.add("mvn");
        args.add("-B");
        args.add("-ntp");
        args.add(policy.goal().mavenGoal());
        args.add("-DargLine=-Xmx" + policy.surefireForkHeapMb() + "m");

        if (!activeProfiles.isEmpty() || !inactiveProfiles.isEmpty()) {
            List<String> profileFlags = new ArrayList<>(activeProfiles);
            for (String inactive : inactiveProfiles) {
                profileFlags.add("!" + inactive);
            }
            args.add("-P" + String.join(",", profileFlags));
        }

        if (userProperties != null && !userProperties.isEmpty()) {
            userProperties.entrySet().stream()
                    .sorted(Map.Entry.comparingByKey())
                    .forEach(entry -> args.add("-D" + entry.getKey() + "=" + entry.getValue()));
        }
        return args;
    }

    /**
     * Detects genuine container/JVM memory or resource exhaustion separately from
     * dependency incompatibilities or test assertion failures.
     */
    static boolean isResourceExhaustion(int exitCode, String stdout, String stderr) {
        if (exitCode == 137) {
            return true;
        }
        String combined = ((stdout == null ? "" : stdout) + "\n" + (stderr == null ? "" : stderr)).toLowerCase();
        return combined.contains("java.lang.outofmemoryerror")
                || combined.contains("java heap space")
                || combined.contains("gc overhead limit exceeded")
                || combined.contains("outofmemoryerror: metaspace")
                || combined.contains("unable to create native thread")
                || combined.contains("cannot allocate memory");
    }

    private String selectDockerMavenImage(String jdkVersion) {
        int major = 21;
        if (jdkVersion != null) {
            Matcher matcher = MAJOR_JDK_PATTERN.matcher(jdkVersion.trim());
            if (matcher.find()) {
                try {
                    int parsed = Integer.parseInt(matcher.group(1));
                    if (parsed == 8 || parsed == 11 || parsed == 17 || parsed == 21) {
                        major = parsed;
                    }
                } catch (NumberFormatException ignored) {
                    // Fall back to JDK 21 image.
                }
            }
        }
        return "maven:" + DEFAULT_MAVEN_VERSION + "-eclipse-temurin-" + major;
    }

    private void validateSafeIdentifiers(List<String> values, String label) {
        for (String val : values) {
            if (val == null || !SAFE_TOKEN_PATTERN.matcher(val).matches()) {
                throw new IllegalArgumentException("Invalid " + label + " identifier: " + val);
            }
        }
    }

    private void validateSafeProperties(Map<String, String> props) {
        if (props == null) {
            return;
        }
        for (Map.Entry<String, String> entry : props.entrySet()) {
            if (entry.getKey() == null || !SAFE_TOKEN_PATTERN.matcher(entry.getKey()).matches()) {
                throw new IllegalArgumentException("Invalid property key: " + entry.getKey());
            }
            String value = entry.getValue();
            if (value != null && !SAFE_TOKEN_PATTERN.matcher(value).matches()) {
                throw new IllegalArgumentException("Invalid property value for key: " + entry.getKey());
            }
        }
    }

    private void copyProjectSnapshotSafely(Path sourceRoot, Path targetRoot) throws IOException {
        Path normalizedSource = sourceRoot.toAbsolutePath().normalize();
        try (Stream<Path> stream = Files.walk(normalizedSource)) {
            for (Path src : stream.toList()) {
                Path rel = normalizedSource.relativize(src);
                String relStr = rel.toString().replace('\\', '/');
                if (relStr.isEmpty()) {
                    continue;
                }
                if (relStr.equals(".git") || relStr.startsWith(".git/")
                        || relStr.equals(".env") || relStr.endsWith("/.env")) {
                    continue;
                }
                Path dest = targetRoot.resolve(rel).normalize();
                if (!dest.startsWith(targetRoot)) {
                    throw new IOException("Invalid path during project copy: " + relStr);
                }
                if (Files.isDirectory(src)) {
                    Files.createDirectories(dest);
                } else {
                    Files.createDirectories(dest.getParent());
                    Files.copy(src, dest);
                }
            }
        }
    }

    private void writeMavenPoms(List<BuildFileContent> buildFiles, Path targetRoot) throws IOException {
        for (BuildFileContent file : buildFiles) {
            if (file.buildTool() != BuildTool.MAVEN) {
                continue;
            }
            Path rel = Path.of(file.filePath()).normalize();
            if (rel.isAbsolute() || rel.startsWith("..")) {
                throw new IOException("Invalid POM path: " + file.filePath());
            }
            Path dest = targetRoot.resolve(rel).normalize();
            if (!dest.startsWith(targetRoot)) {
                throw new IOException("Invalid POM destination: " + file.filePath());
            }
            Files.createDirectories(dest.getParent());
            Files.writeString(dest, file.content());
        }
    }

    private List<String> sanitizeDockerArgsForDisplay(List<String> args) {
        List<String> sanitized = new ArrayList<>(args.size());
        for (String arg : args) {
            if (arg.endsWith(":/workspace")) {
                sanitized.add("<isolated-workspace>:/workspace");
            } else {
                sanitized.add(sanitizeSecrets(arg));
            }
        }
        return sanitized;
    }

    private String sanitizeSecrets(String text) {
        if (text == null) {
            return "";
        }
        return text
                .replaceAll("(https?://)[^/@\\s]+@", "$1***@")
                .replaceAll("(?i)(ghp_|github_pat_|Bearer\\s+)[A-Za-z0-9_.-]+", "$1***");
    }

    private void deleteQuietly(Path dir) {
        if (dir == null || !Files.exists(dir)) {
            return;
        }
        try (Stream<Path> paths = Files.walk(dir)) {
            for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) {
                Files.deleteIfExists(path);
            }
        } catch (IOException ignored) {
            // Best-effort temp cleanup.
        }
    }
}
