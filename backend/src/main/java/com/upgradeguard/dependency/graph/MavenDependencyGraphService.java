package com.upgradeguard.dependency.graph;

import com.upgradeguard.dependency.discovery.BuildFileContent;
import com.upgradeguard.dependency.discovery.ContextEffectiveModelBundle;
import com.upgradeguard.dependency.discovery.ContextEffectiveModelResult;
import com.upgradeguard.dependency.discovery.DependencyExclusion;
import com.upgradeguard.dependency.discovery.DiscoveryDiagnostic;
import com.upgradeguard.dependency.discovery.EffectiveDependencyEntry;
import com.upgradeguard.dependency.discovery.EffectiveModelStatus;
import com.upgradeguard.dependency.discovery.EffectivePomModel;
import com.upgradeguard.dependency.discovery.EffectiveRepository;
import com.upgradeguard.dependency.discovery.MavenBuildContext;
import com.upgradeguard.dependency.discovery.MavenEffectiveModelBuilder;
import org.apache.maven.repository.internal.MavenRepositorySystemUtils;
import org.eclipse.aether.ConfigurationProperties;
import org.eclipse.aether.DefaultRepositorySystemSession;
import org.eclipse.aether.RepositorySystem;
import org.eclipse.aether.artifact.Artifact;
import org.eclipse.aether.artifact.DefaultArtifact;
import org.eclipse.aether.collection.CollectRequest;
import org.eclipse.aether.collection.CollectResult;
import org.eclipse.aether.collection.DependencyCollectionException;
import org.eclipse.aether.graph.Dependency;
import org.eclipse.aether.graph.DependencyNode;
import org.eclipse.aether.graph.Exclusion;
import org.eclipse.aether.repository.LocalRepository;
import org.eclipse.aether.repository.RemoteRepository;
import org.eclipse.aether.repository.RepositoryPolicy;
import org.eclipse.aether.resolution.ArtifactRequest;
import org.eclipse.aether.resolution.ArtifactResolutionException;
import org.eclipse.aether.resolution.ArtifactResult;
import org.eclipse.aether.supplier.RepositorySystemSupplier;
import org.eclipse.aether.util.graph.manager.DependencyManagerUtils;
import org.eclipse.aether.util.graph.transformer.ConflictResolver;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;

/**
 * Resolves context-specific transitive Maven dependency graphs from
 * Checkpoint 2 effective Maven models using Apache Maven Resolver (Aether).
 *
 * <p>Each context is resolved with a fresh {@link DefaultRepositorySystemSession}
 * so mutable state, caches, or failures cannot leak across build contexts.
 * Never executes Maven lifecycle goals or project plugins.
 */
@Service
public class MavenDependencyGraphService {

    private final MavenEffectiveModelBuilder effectiveModelBuilder;
    private final RepositorySystem repositorySystem;

    @Autowired
    public MavenDependencyGraphService(MavenEffectiveModelBuilder effectiveModelBuilder) {
        this(effectiveModelBuilder, new RepositorySystemSupplier().get());
    }

    public MavenDependencyGraphService(
            MavenEffectiveModelBuilder effectiveModelBuilder,
            RepositorySystem repositorySystem
    ) {
        this.effectiveModelBuilder = Objects.requireNonNull(
                effectiveModelBuilder,
                "effectiveModelBuilder must not be null"
        );
        this.repositorySystem = Objects.requireNonNull(
                repositorySystem,
                "repositorySystem must not be null"
        );
    }

    public List<ContextDependencyGraphResult> resolveForContexts(
            List<BuildFileContent> buildFiles,
            List<MavenBuildContext> contexts,
            MavenResolverConfiguration configuration
    ) {
        Objects.requireNonNull(contexts, "contexts must not be null");
        Objects.requireNonNull(configuration, "configuration must not be null");

        if (contexts.isEmpty()) {
            return List.of();
        }

        List<ContextEffectiveModelBundle> bundles =
                effectiveModelBuilder.buildForContextsWithModels(buildFiles, contexts);

        List<ContextDependencyGraphResult> results = new ArrayList<>(bundles.size());
        for (ContextEffectiveModelBundle bundle : bundles) {
            try {
                results.add(resolveFromBundle(bundle, configuration));
            } catch (Exception e) {
                ContextEffectiveModelResult modelResult = bundle.result();
                String contextId = modelResult.contextId();
                String reason = "Dependency graph resolution failed for context '"
                        + contextId + "': " + e.getMessage();
                List<DiscoveryDiagnostic> diagnostics = new ArrayList<>(modelResult.diagnostics());
                diagnostics.add(new DiscoveryDiagnostic(contextId, "ERROR", reason));
                results.add(new ContextDependencyGraphResult(
                        contextId,
                        modelResult.context(),
                        ResolutionStatus.FAILED,
                        modelResult.status(),
                        List.copyOf(modelResult.activeProfileIds()),
                        List.of(),
                        diagnostics,
                        reason
                ));
            }
        }
        return List.copyOf(results);
    }

    public ContextDependencyGraphResult resolveForContext(
            List<BuildFileContent> buildFiles,
            MavenBuildContext context,
            MavenResolverConfiguration configuration
    ) throws IOException {
        Objects.requireNonNull(context, "context must not be null");
        Objects.requireNonNull(configuration, "configuration must not be null");

        ContextEffectiveModelBundle bundle =
                effectiveModelBuilder.buildForContextWithModels(buildFiles, context);
        return resolveFromBundle(bundle, configuration);
    }

    private ContextDependencyGraphResult resolveFromBundle(
            ContextEffectiveModelBundle bundle,
            MavenResolverConfiguration configuration
    ) throws IOException {
        ContextEffectiveModelResult modelResult = bundle.result();
        String contextId = modelResult.contextId();
        List<String> activeProfileIds = List.copyOf(modelResult.activeProfileIds());
        List<DiscoveryDiagnostic> diagnostics = new ArrayList<>(modelResult.diagnostics());

        if (modelResult.status() == EffectiveModelStatus.FAILED) {
            return new ContextDependencyGraphResult(
                    contextId,
                    modelResult.context(),
                    ResolutionStatus.FAILED,
                    modelResult.status(),
                    activeProfileIds,
                    List.of(),
                    diagnostics,
                    modelResult.failureReason()
            );
        }

        Files.createDirectories(configuration.localRepositoryDirectory());

        List<EffectivePomModel> sortedPoms = bundle.effectivePoms().stream()
                .sorted(Comparator.comparing(EffectivePomModel::sourceFile))
                .toList();

        List<ModuleDependencyGraph> moduleGraphs = new ArrayList<>(sortedPoms.size());
        int successModules = 0;
        int partialModules = 0;
        List<String> failedModules = new ArrayList<>();

        for (EffectivePomModel pom : sortedPoms) {
            ModuleDependencyGraph moduleGraph = resolveModule(
                    pom,
                    modelResult.context(),
                    configuration
            );
            moduleGraphs.add(moduleGraph);
            diagnostics.addAll(moduleGraph.diagnostics());

            switch (moduleGraph.status()) {
                case SUCCESS -> successModules++;
                case PARTIAL -> partialModules++;
                case FAILED -> failedModules.add(pom.sourceFile());
            }
        }

        ResolutionStatus overallStatus;
        String failureReason = modelResult.failureReason();

        if (sortedPoms.isEmpty()) {
            overallStatus = modelResult.status() == EffectiveModelStatus.SUCCESS
                    ? ResolutionStatus.SUCCESS
                    : ResolutionStatus.PARTIAL;
        } else if (successModules == sortedPoms.size()
                && modelResult.status() == EffectiveModelStatus.SUCCESS) {
            overallStatus = ResolutionStatus.SUCCESS;
        } else if (successModules == 0 && partialModules == 0) {
            overallStatus = ResolutionStatus.FAILED;
            if (failureReason == null) {
                failureReason = "Context '" + contextId + "' failed dependency resolution for all modules: "
                        + failedModules;
            }
        } else {
            overallStatus = ResolutionStatus.PARTIAL;
            if (failureReason == null) {
                failureReason = "Context '" + contextId + "' completed with partial/failed dependency resolution"
                        + (failedModules.isEmpty() ? "" : "; failed modules=" + failedModules);
            }
        }

        return new ContextDependencyGraphResult(
                contextId,
                modelResult.context(),
                overallStatus,
                modelResult.status(),
                activeProfileIds,
                moduleGraphs,
                diagnostics,
                failureReason
        );
    }

    private ModuleDependencyGraph resolveModule(
            EffectivePomModel pom,
            MavenBuildContext context,
            MavenResolverConfiguration configuration
    ) {
        String rootNodeId = formatRootNodeId(pom);
        List<DiscoveryDiagnostic> diagnostics = new ArrayList<>();
        List<UnresolvedArtifactInfo> unresolvedArtifacts = new ArrayList<>();

        List<RemoteRepository> repositories = buildRepositories(pom, configuration, diagnostics);
        DefaultRepositorySystemSession session = createSession(context, configuration);

        CollectRequest collectRequest = new CollectRequest();
        collectRequest.setRepositories(repositories);

        if (isValidRootCoordinates(pom)) {
            collectRequest.setRootArtifact(new DefaultArtifact(
                    pom.groupId(),
                    pom.artifactId(),
                    pom.packaging(),
                    pom.version()
            ));
        }

        boolean missingDirectVersion = false;
        for (EffectiveDependencyEntry entry : pom.dependencies()) {
            if (entry.version() == null || entry.version().isBlank()) {
                missingDirectVersion = true;
                String coord = formatArtifactKey(entry.groupId(), entry.artifactId(), entry.type(), entry.classifier());
                String reason = "Direct dependency has no resolved version in effective model: " + coord;
                diagnostics.add(new DiscoveryDiagnostic(pom.sourceFile(), "ERROR", reason));
                unresolvedArtifacts.add(new UnresolvedArtifactInfo(coord, reason, "effective-model"));
                continue;
            }
            collectRequest.addDependency(toAetherDependency(entry));
        }

        for (EffectiveDependencyEntry entry : pom.managedDependencies()) {
            if (entry.version() == null || entry.version().isBlank()) {
                continue;
            }
            collectRequest.addManagedDependency(toAetherDependency(entry));
        }

        DependencyNode rootNode = null;
        List<Exception> collectionExceptions = List.of();
        try {
            CollectResult collectResult = repositorySystem.collectDependencies(session, collectRequest);
            rootNode = collectResult.getRoot();
            collectionExceptions = collectResult.getExceptions() == null
                    ? List.of()
                    : collectResult.getExceptions();
        } catch (DependencyCollectionException e) {
            CollectResult partialResult = e.getResult();
            if (partialResult != null) {
                rootNode = partialResult.getRoot();
                collectionExceptions = partialResult.getExceptions() == null
                        ? List.of(e)
                        : partialResult.getExceptions();
            } else {
                collectionExceptions = List.of(e);
            }
        }

        String repoSummary = formatRepositorySummary(repositories);
        for (Exception ex : collectionExceptions) {
            String message = sanitizeSensitiveText(ex.getMessage());
            diagnostics.add(new DiscoveryDiagnostic(
                    pom.sourceFile(),
                    "ERROR",
                    "[context=" + safeContextId(context) + "] Collection error: " + message
            ));
            unresolvedArtifacts.add(new UnresolvedArtifactInfo(
                    extractCoordinateHint(ex),
                    message,
                    repoSummary
            ));
        }

        if (rootNode == null) {
            ResolutionStatus status = unresolvedArtifacts.isEmpty()
                    ? ResolutionStatus.FAILED
                    : ResolutionStatus.FAILED;
            return new ModuleDependencyGraph(
                    pom.sourceFile(),
                    rootNodeId,
                    status,
                    List.of(),
                    List.of(),
                    List.of(),
                    sortUnresolved(unresolvedArtifacts),
                    diagnostics
            );
        }

        Map<String, MutableNodeState> nodeStates = new TreeMap<>();
        List<DependencyEdgeInfo> edges = new ArrayList<>();
        List<PendingConflict> pendingConflicts = new ArrayList<>();
        Map<String, Artifact> winningArtifacts = new LinkedHashMap<>();
        boolean depthLimitHit = false;

        List<String> rootPath = List.of(rootNodeId);
        Set<String> activeAncestors = new LinkedHashSet<>();
        activeAncestors.add(rootNodeId);

        List<DependencyNode> topLevelChildren = sortChildNodes(rootNode.getChildren());
        for (DependencyNode child : topLevelChildren) {
            if (walkNode(
                    child,
                    rootNodeId,
                    1,
                    rootPath,
                    activeAncestors,
                    configuration.maxDepth(),
                    nodeStates,
                    edges,
                    pendingConflicts,
                    winningArtifacts,
                    diagnostics,
                    pom.sourceFile()
            )) {
                depthLimitHit = true;
            }
        }

        resolveWinningArtifacts(
                session,
                repositories,
                winningArtifacts,
                nodeStates,
                unresolvedArtifacts,
                diagnostics,
                pom.sourceFile(),
                safeContextId(context),
                repoSummary
        );

        List<DependencyConflictInfo> conflicts = buildConflictRecords(pendingConflicts, nodeStates);
        List<DependencyNodeInfo> nodes = buildNodeInfos(nodeStates);
        List<DependencyEdgeInfo> sortedEdges = edges.stream()
                .sorted(Comparator
                        .comparing((DependencyEdgeInfo e) -> String.join(" -> ", e.path()))
                        .thenComparing(e -> e.outcome().name()))
                .toList();
        List<UnresolvedArtifactInfo> sortedUnresolved = sortUnresolved(unresolvedArtifacts);

        boolean hasErrors = missingDirectVersion
                || !collectionExceptions.isEmpty()
                || !sortedUnresolved.isEmpty()
                || depthLimitHit
                || diagnostics.stream().anyMatch(d -> "ERROR".equals(d.severity()));

        ResolutionStatus status;
        if (!hasErrors) {
            status = ResolutionStatus.SUCCESS;
        } else if (nodes.stream().anyMatch(DependencyNodeInfo::resolved)) {
            status = ResolutionStatus.PARTIAL;
        } else if (nodes.isEmpty() && !hasErrors) {
            status = ResolutionStatus.SUCCESS;
        } else {
            status = ResolutionStatus.FAILED;
        }

        return new ModuleDependencyGraph(
                pom.sourceFile(),
                rootNodeId,
                status,
                nodes,
                sortedEdges,
                conflicts,
                sortedUnresolved,
                diagnostics
        );
    }

    private boolean walkNode(
            DependencyNode node,
            String parentNodeId,
            int depth,
            List<String> parentPath,
            Set<String> activeAncestors,
            int maxDepth,
            Map<String, MutableNodeState> nodeStates,
            List<DependencyEdgeInfo> edges,
            List<PendingConflict> pendingConflicts,
            Map<String, Artifact> winningArtifacts,
            List<DiscoveryDiagnostic> diagnostics,
            String sourceFile
    ) {
        Artifact artifact = node.getArtifact();
        Dependency dependency = node.getDependency();
        String childNodeId = formatNodeId(artifact);
        String artifactKey = formatArtifactKey(
                artifact.getGroupId(),
                artifact.getArtifactId(),
                artifact.getExtension(),
                artifact.getClassifier()
        );

        List<String> currentPath = new ArrayList<>(parentPath);
        currentPath.add(childNodeId);

        String declaredVersion = DependencyManagerUtils.getPremanagedVersion(node);
        if (declaredVersion == null || declaredVersion.isBlank()) {
            declaredVersion = artifact.getVersion();
        }

        Object originalScopeObj = node.getData() == null
                ? null
                : node.getData().get(ConflictResolver.NODE_DATA_ORIGINAL_SCOPE);
        String premanagedScope = DependencyManagerUtils.getPremanagedScope(node);
        String effectiveScope = dependency == null || dependency.getScope() == null
                ? "compile"
                : dependency.getScope();
        String originalScope = originalScopeObj != null
                ? originalScopeObj.toString()
                : (premanagedScope != null ? premanagedScope : effectiveScope);
        boolean optional = dependency != null && dependency.isOptional();

        int managedBits = node.getManagedBits();
        boolean managedVersion = (managedBits & DependencyNode.MANAGED_VERSION) != 0;
        boolean managedScope = (managedBits & DependencyNode.MANAGED_SCOPE) != 0;

        DependencyNode winner = node.getData() == null
                ? null
                : (DependencyNode) node.getData().get(ConflictResolver.NODE_DATA_WINNER);
        List<? extends Artifact> relocations = node.getRelocations() == null
                ? List.of()
                : node.getRelocations();

        if (winner != null) {
            String winnerNodeId = formatNodeId(winner.getArtifact());
            String winnerVersion = winner.getArtifact().getVersion();
            boolean isConflict = !Objects.equals(winnerVersion, artifact.getVersion());

            DependencyEdgeOutcome outcome = isConflict
                    ? DependencyEdgeOutcome.OMITTED_FOR_CONFLICT
                    : DependencyEdgeOutcome.OMITTED_FOR_DUPLICATE;
            String reason;
            if (isConflict) {
                boolean winnerManaged = (winner.getManagedBits() & DependencyNode.MANAGED_VERSION) != 0;
                reason = winnerManaged
                        ? "omitted for conflict with " + winnerVersion + " (managed version override)"
                        : "omitted for conflict with " + winnerVersion + " (nearest definition wins)";
                pendingConflicts.add(new PendingConflict(
                        artifactKey,
                        winnerNodeId,
                        winnerVersion,
                        artifact.getVersion(),
                        String.join(" -> ", currentPath),
                        reason
                ));
            } else {
                reason = "omitted for duplicate (already selected at another path)";
            }

            edges.add(new DependencyEdgeInfo(
                    parentNodeId,
                    childNodeId,
                    artifact.getGroupId(),
                    artifact.getArtifactId(),
                    declaredVersion,
                    winnerVersion,
                    effectiveScope,
                    originalScope,
                    optional,
                    depth,
                    outcome,
                    winnerNodeId,
                    winnerVersion,
                    currentPath,
                    reason
            ));
            return false;
        }

        DependencyEdgeOutcome outcome = relocations.isEmpty()
                ? DependencyEdgeOutcome.SELECTED
                : DependencyEdgeOutcome.RELOCATED;
        List<String> relocatedFrom = relocations.stream()
                .map(this::formatNodeId)
                .toList();

        StringBuilder reasonBuilder = new StringBuilder();
        if (!relocations.isEmpty()) {
            reasonBuilder.append("relocated from ").append(String.join(", ", relocatedFrom));
        } else if (managedVersion) {
            reasonBuilder.append("selected (managed version override from ").append(declaredVersion).append(")");
        } else {
            reasonBuilder.append("selected");
        }
        if (!Objects.equals(originalScope, effectiveScope)) {
            reasonBuilder.append("; scope propagated ").append(originalScope).append(" -> ").append(effectiveScope);
        }

        MutableNodeState state = nodeStates.computeIfAbsent(
                childNodeId,
                k -> new MutableNodeState(
                        childNodeId,
                        artifact.getGroupId(),
                        artifact.getArtifactId(),
                        artifact.getVersion(),
                        artifact.getExtension(),
                        artifact.getClassifier(),
                        effectiveScope,
                        optional,
                        depth
                )
        );
        state.recordVisit(depth, managedVersion, managedScope, relocatedFrom, currentPath);
        winningArtifacts.putIfAbsent(childNodeId, artifact);

        edges.add(new DependencyEdgeInfo(
                parentNodeId,
                childNodeId,
                artifact.getGroupId(),
                artifact.getArtifactId(),
                declaredVersion,
                artifact.getVersion(),
                effectiveScope,
                originalScope,
                optional,
                depth,
                outcome,
                childNodeId,
                artifact.getVersion(),
                currentPath,
                reasonBuilder.toString()
        ));

        if (!activeAncestors.add(childNodeId)) {
            diagnostics.add(new DiscoveryDiagnostic(
                    sourceFile,
                    "WARNING",
                    "Detected dependency cycle involving " + childNodeId + "; stopping recursion."
            ));
            return false;
        }

        boolean depthLimitHit = false;
        try {
            List<DependencyNode> children = sortChildNodes(node.getChildren());
            if (!children.isEmpty() && depth >= maxDepth) {
                depthLimitHit = true;
                diagnostics.add(new DiscoveryDiagnostic(
                        sourceFile,
                        "WARNING",
                        "Maximum dependency depth (" + maxDepth + ") exceeded at " + childNodeId
                ));
                edges.add(new DependencyEdgeInfo(
                        childNodeId,
                        childNodeId,
                        artifact.getGroupId(),
                        artifact.getArtifactId(),
                        declaredVersion,
                        artifact.getVersion(),
                        effectiveScope,
                        originalScope,
                        optional,
                        depth + 1,
                        DependencyEdgeOutcome.DEPTH_LIMIT_EXCEEDED,
                        childNodeId,
                        artifact.getVersion(),
                        currentPath,
                        "Traversal stopped at configured maxDepth=" + maxDepth
                ));
                return true;
            }

            for (DependencyNode child : children) {
                if (walkNode(
                        child,
                        childNodeId,
                        depth + 1,
                        currentPath,
                        activeAncestors,
                        maxDepth,
                        nodeStates,
                        edges,
                        pendingConflicts,
                        winningArtifacts,
                        diagnostics,
                        sourceFile
                )) {
                    depthLimitHit = true;
                }
            }
        } finally {
            activeAncestors.remove(childNodeId);
        }

        return depthLimitHit;
    }

    private void resolveWinningArtifacts(
            DefaultRepositorySystemSession session,
            List<RemoteRepository> repositories,
            Map<String, Artifact> winningArtifacts,
            Map<String, MutableNodeState> nodeStates,
            List<UnresolvedArtifactInfo> unresolvedArtifacts,
            List<DiscoveryDiagnostic> diagnostics,
            String sourceFile,
            String contextId,
            String repoSummary
    ) {
        if (winningArtifacts.isEmpty()) {
            return;
        }

        List<ArtifactRequest> requests = new ArrayList<>(winningArtifacts.size());
        List<String> nodeIdOrder = new ArrayList<>(winningArtifacts.size());
        for (Map.Entry<String, Artifact> entry : winningArtifacts.entrySet()) {
            nodeIdOrder.add(entry.getKey());
            requests.add(new ArtifactRequest(entry.getValue(), repositories, null));
        }

        List<ArtifactResult> results;
        try {
            results = repositorySystem.resolveArtifacts(session, requests);
        } catch (ArtifactResolutionException e) {
            results = e.getResults() == null ? List.of() : e.getResults();
        }

        for (int i = 0; i < nodeIdOrder.size(); i++) {
            String nodeId = nodeIdOrder.get(i);
            MutableNodeState state = nodeStates.get(nodeId);
            if (i >= results.size()) {
                String msg = "No artifact resolution result returned for " + nodeId;
                state.resolved = false;
                state.resolutionError = msg;
                unresolvedArtifacts.add(new UnresolvedArtifactInfo(nodeId, msg, repoSummary));
                diagnostics.add(new DiscoveryDiagnostic(
                        sourceFile, "ERROR", "[context=" + contextId + "] " + msg
                ));
                continue;
            }

            ArtifactResult result = results.get(i);
            if (result.isResolved()) {
                state.resolved = true;
                state.resolutionError = null;
            } else {
                String msg = result.getExceptions().isEmpty()
                        ? "Artifact could not be resolved: " + nodeId
                        : sanitizeSensitiveText(result.getExceptions().get(0).getMessage());
                state.resolved = false;
                state.resolutionError = msg;
                unresolvedArtifacts.add(new UnresolvedArtifactInfo(nodeId, msg, repoSummary));
                diagnostics.add(new DiscoveryDiagnostic(
                        sourceFile, "ERROR", "[context=" + contextId + "] Unresolved artifact " + nodeId + ": " + msg
                ));
            }
        }
    }

    private DefaultRepositorySystemSession createSession(
            MavenBuildContext context,
            MavenResolverConfiguration configuration
    ) {
        DefaultRepositorySystemSession session = MavenRepositorySystemUtils.newSession();
        LocalRepository localRepo = new LocalRepository(
                configuration.localRepositoryDirectory().toFile()
        );
        session.setLocalRepositoryManager(
                repositorySystem.newLocalRepositoryManager(session, localRepo)
        );

        // Keep losing nodes and pre-managed metadata so mediation and overrides are explicit.
        session.setConfigProperty(ConflictResolver.CONFIG_PROP_VERBOSE, true);
        session.setConfigProperty(DependencyManagerUtils.CONFIG_PROP_VERBOSE, true);
        session.setConfigProperty(ConfigurationProperties.CONNECT_TIMEOUT, configuration.connectTimeoutMs());
        session.setConfigProperty(ConfigurationProperties.REQUEST_TIMEOUT, configuration.requestTimeoutMs());
        session.setOffline(configuration.offline());

        Map<String, String> systemProps = new LinkedHashMap<>(context.systemProperties());
        putIfAbsent(systemProps, "java.version", context.jdkVersion());
        putIfAbsent(systemProps, "os.name", context.osName());
        putIfAbsent(systemProps, "os.arch", context.osArch());
        putIfAbsent(systemProps, "os.version", context.osVersion());
        session.setSystemProperties(systemProps);
        session.setUserProperties(new LinkedHashMap<>(context.userProperties()));

        return session;
    }

    private List<RemoteRepository> buildRepositories(
            EffectivePomModel pom,
            MavenResolverConfiguration configuration,
            List<DiscoveryDiagnostic> diagnostics
    ) {
        List<RemoteRepository> repositories = new ArrayList<>();
        Set<String> seenIds = new LinkedHashSet<>();

        for (EffectiveRepository repo : configuration.additionalRepositories()) {
            addRepositoryIfValid(repo, true, pom.sourceFile(), repositories, seenIds, diagnostics);
        }

        if (configuration.allowPomRepositories()) {
            for (EffectiveRepository repo : pom.repositories()) {
                addRepositoryIfValid(
                        repo,
                        configuration.allowPomFileRepositories(),
                        pom.sourceFile(),
                        repositories,
                        seenIds,
                        diagnostics
                );
            }
        }

        if (configuration.mavenCentralEnabled() && seenIds.add("central")) {
            repositories.add(new RemoteRepository.Builder(
                    "central",
                    "default",
                    MavenResolverConfiguration.MAVEN_CENTRAL_URL
            ).build());
        }

        return repositories;
    }

    private void addRepositoryIfValid(
            EffectiveRepository repo,
            boolean allowFileProtocol,
            String sourceFile,
            List<RemoteRepository> target,
            Set<String> seenIds,
            List<DiscoveryDiagnostic> diagnostics
    ) {
        if (repo.url() == null || repo.url().isBlank()) {
            diagnostics.add(new DiscoveryDiagnostic(
                    sourceFile,
                    "WARNING",
                    "Skipped repository '" + repo.id() + "' with empty URL."
            ));
            return;
        }

        URI uri;
        try {
            uri = URI.create(repo.url().trim());
        } catch (IllegalArgumentException e) {
            diagnostics.add(new DiscoveryDiagnostic(
                    sourceFile,
                    "WARNING",
                    "Unsupported repository URL for '" + repo.id() + "': " + sanitizeSensitiveText(repo.url())
            ));
            return;
        }

        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ENGLISH);
        boolean allowed = switch (scheme) {
            case "http", "https" -> true;
            case "file" -> allowFileProtocol;
            default -> false;
        };

        if (!allowed) {
            diagnostics.add(new DiscoveryDiagnostic(
                    sourceFile,
                    "WARNING",
                    "Unsupported or disallowed repository protocol '" + scheme
                            + "' for repository '" + repo.id() + "' (" + sanitizeUri(uri) + ")."
            ));
            return;
        }

        String id = (repo.id() == null || repo.id().isBlank()) ? "repo-" + (target.size() + 1) : repo.id().trim();
        if (!seenIds.add(id)) {
            return;
        }

        RemoteRepository.Builder builder = new RemoteRepository.Builder(id, repo.layout(), repo.url().trim());
        builder.setReleasePolicy(new RepositoryPolicy(
                repo.releasesEnabled(),
                RepositoryPolicy.UPDATE_POLICY_DAILY,
                RepositoryPolicy.CHECKSUM_POLICY_WARN
        ));
        builder.setSnapshotPolicy(new RepositoryPolicy(
                repo.snapshotsEnabled(),
                RepositoryPolicy.UPDATE_POLICY_DAILY,
                RepositoryPolicy.CHECKSUM_POLICY_WARN
        ));
        target.add(builder.build());
    }

    private Dependency toAetherDependency(EffectiveDependencyEntry entry) {
        Artifact artifact = new DefaultArtifact(
                entry.groupId(),
                entry.artifactId(),
                entry.classifier(),
                entry.type(),
                entry.version()
        );
        List<Exclusion> exclusions = new ArrayList<>(entry.exclusions().size());
        for (DependencyExclusion exclusion : entry.exclusions()) {
            exclusions.add(new Exclusion(exclusion.groupId(), exclusion.artifactId(), "*", "*"));
        }
        return new Dependency(artifact, entry.scope(), entry.optional(), exclusions);
    }

    private List<DependencyNode> sortChildNodes(List<DependencyNode> children) {
        if (children == null || children.isEmpty()) {
            return List.of();
        }
        return children.stream()
                .sorted(Comparator
                        .comparing((DependencyNode n) -> formatArtifactKey(
                                n.getArtifact().getGroupId(),
                                n.getArtifact().getArtifactId(),
                                n.getArtifact().getExtension(),
                                n.getArtifact().getClassifier()
                        ))
                        .thenComparing(n -> n.getArtifact().getVersion() == null ? "" : n.getArtifact().getVersion())
                        .thenComparing(n -> n.getDependency() == null || n.getDependency().getScope() == null
                                ? "" : n.getDependency().getScope()))
                .toList();
    }

    private List<DependencyConflictInfo> buildConflictRecords(
            List<PendingConflict> pendingConflicts,
            Map<String, MutableNodeState> nodeStates
    ) {
        List<DependencyConflictInfo> conflicts = new ArrayList<>(pendingConflicts.size());
        for (PendingConflict pending : pendingConflicts) {
            MutableNodeState winnerState = nodeStates.get(pending.winnerNodeId());
            String winnerPath = (winnerState != null && !winnerState.paths.isEmpty())
                    ? String.join(" -> ", winnerState.paths.iterator().next())
                    : pending.winnerNodeId();
            conflicts.add(new DependencyConflictInfo(
                    pending.artifactKey(),
                    pending.winnerNodeId(),
                    pending.winnerVersion(),
                    pending.omittedVersion(),
                    winnerPath,
                    pending.omittedPath(),
                    pending.reason()
            ));
        }
        return conflicts.stream()
                .sorted(Comparator
                        .comparing(DependencyConflictInfo::artifactKey)
                        .thenComparing(DependencyConflictInfo::omittedPath)
                        .thenComparing(DependencyConflictInfo::omittedVersion))
                .toList();
    }

    private List<DependencyNodeInfo> buildNodeInfos(Map<String, MutableNodeState> nodeStates) {
        List<DependencyNodeInfo> nodes = new ArrayList<>(nodeStates.size());
        for (MutableNodeState state : nodeStates.values()) {
            List<List<String>> sortedPaths = state.paths.stream()
                    .sorted(Comparator.comparing(p -> String.join(" -> ", p)))
                    .toList();
            nodes.add(new DependencyNodeInfo(
                    state.nodeId,
                    state.groupId,
                    state.artifactId,
                    state.version,
                    state.type,
                    state.classifier,
                    state.scope,
                    state.optional,
                    state.minDepth == 1,
                    state.minDepth,
                    state.resolved,
                    state.managedVersion,
                    state.managedScope,
                    List.copyOf(state.relocatedFrom),
                    sortedPaths,
                    state.resolutionError
            ));
        }
        return nodes;
    }

    private List<UnresolvedArtifactInfo> sortUnresolved(List<UnresolvedArtifactInfo> unresolved) {
        return unresolved.stream()
                .sorted(Comparator
                        .comparing(UnresolvedArtifactInfo::coordinate)
                        .thenComparing(UnresolvedArtifactInfo::reason))
                .toList();
    }

    private boolean isValidRootCoordinates(EffectivePomModel pom) {
        return pom.groupId() != null && !pom.groupId().isBlank()
                && pom.artifactId() != null && !pom.artifactId().isBlank()
                && pom.version() != null && !pom.version().isBlank();
    }

    private String formatRootNodeId(EffectivePomModel pom) {
        String g = pom.groupId() == null ? "unknown" : pom.groupId();
        String a = pom.artifactId() == null ? "unknown" : pom.artifactId();
        String v = pom.version() == null ? "unknown" : pom.version();
        return g + ":" + a + ":" + pom.packaging() + ":" + v;
    }

    private String formatNodeId(Artifact artifact) {
        String key = formatArtifactKey(
                artifact.getGroupId(),
                artifact.getArtifactId(),
                artifact.getExtension(),
                artifact.getClassifier()
        );
        return key + ":" + (artifact.getVersion() == null ? "" : artifact.getVersion());
    }

    private String formatArtifactKey(String groupId, String artifactId, String type, String classifier) {
        String normalizedType = (type == null || type.isBlank()) ? "jar" : type;
        if (classifier == null || classifier.isBlank()) {
            return groupId + ":" + artifactId + ":" + normalizedType;
        }
        return groupId + ":" + artifactId + ":" + normalizedType + ":" + classifier;
    }

    private String formatRepositorySummary(List<RemoteRepository> repositories) {
        if (repositories.isEmpty()) {
            return "none";
        }
        List<String> parts = new ArrayList<>(repositories.size());
        for (RemoteRepository repo : repositories) {
            parts.add(repo.getId() + "=" + sanitizeSensitiveText(repo.getUrl()));
        }
        return String.join(", ", parts);
    }

    private String sanitizeUri(URI uri) {
        if (uri.getRawUserInfo() == null) {
            return uri.toString();
        }
        return uri.getScheme() + "://***@" + (uri.getHost() == null ? "" : uri.getHost())
                + (uri.getPort() > 0 ? ":" + uri.getPort() : "")
                + (uri.getRawPath() == null ? "" : uri.getRawPath());
    }

    private String sanitizeSensitiveText(String text) {
        if (text == null) {
            return "";
        }
        return text.replaceAll("(https?://)[^/@\\s]+@", "$1***@");
    }

    private String extractCoordinateHint(Exception ex) {
        String message = ex.getMessage();
        if (message == null || message.isBlank()) {
            return "unknown";
        }
        return message.length() > 120 ? message.substring(0, 120) : message;
    }

    private String safeContextId(MavenBuildContext context) {
        return (context == null || context.contextId() == null || context.contextId().isBlank())
                ? "unnamed-context"
                : context.contextId();
    }

    private void putIfAbsent(Map<String, String> map, String key, String value) {
        if (value != null && !map.containsKey(key)) {
            map.put(key, value);
        }
    }

    private record PendingConflict(
            String artifactKey,
            String winnerNodeId,
            String winnerVersion,
            String omittedVersion,
            String omittedPath,
            String reason
    ) {
    }

    private static final class MutableNodeState {
        final String nodeId;
        final String groupId;
        final String artifactId;
        final String version;
        final String type;
        final String classifier;
        final String scope;
        final boolean optional;
        int minDepth;
        boolean managedVersion;
        boolean managedScope;
        boolean resolved;
        String resolutionError;
        final Set<String> relocatedFrom = new LinkedHashSet<>();
        final Set<List<String>> paths = new LinkedHashSet<>();

        MutableNodeState(
                String nodeId,
                String groupId,
                String artifactId,
                String version,
                String type,
                String classifier,
                String scope,
                boolean optional,
                int depth
        ) {
            this.nodeId = nodeId;
            this.groupId = groupId;
            this.artifactId = artifactId;
            this.version = version;
            this.type = type;
            this.classifier = classifier;
            this.scope = scope;
            this.optional = optional;
            this.minDepth = depth;
        }

        void recordVisit(
                int depth,
                boolean managedVersion,
                boolean managedScope,
                List<String> relocatedFrom,
                List<String> path
        ) {
            if (depth < this.minDepth) {
                this.minDepth = depth;
            }
            this.managedVersion = this.managedVersion || managedVersion;
            this.managedScope = this.managedScope || managedScope;
            this.relocatedFrom.addAll(relocatedFrom);
            this.paths.add(List.copyOf(path));
        }
    }
}
