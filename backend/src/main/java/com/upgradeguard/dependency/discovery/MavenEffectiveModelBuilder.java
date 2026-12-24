package com.upgradeguard.dependency.discovery;

import org.apache.maven.model.Dependency;
import org.apache.maven.model.Exclusion;
import org.apache.maven.model.Model;
import org.apache.maven.model.Profile;
import org.apache.maven.model.Repository;
import org.apache.maven.model.RepositoryPolicy;
import org.apache.maven.model.building.DefaultModelBuilder;
import org.apache.maven.model.building.DefaultModelBuilderFactory;
import org.apache.maven.model.building.DefaultModelBuildingRequest;
import org.apache.maven.model.building.ModelBuildingException;
import org.apache.maven.model.building.ModelBuildingRequest;
import org.apache.maven.model.building.ModelBuildingResult;
import org.apache.maven.model.building.ModelProblem;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

@Component
public class MavenEffectiveModelBuilder {

    private static final Pattern PROPERTY_PATTERN = Pattern.compile("\\$\\{([^}]+)}");

    private final MavenProfileDiscovery profileDiscovery;
    private final MavenProfileActivationEvaluator activationEvaluator;

    public MavenEffectiveModelBuilder() {
        this(new MavenProfileDiscovery(), new MavenProfileActivationEvaluator());
    }

    @Autowired
    public MavenEffectiveModelBuilder(
            MavenProfileDiscovery profileDiscovery,
            MavenProfileActivationEvaluator activationEvaluator
    ) {
        this.profileDiscovery = Objects.requireNonNull(
                profileDiscovery,
                "profileDiscovery must not be null"
        );
        this.activationEvaluator = Objects.requireNonNull(
                activationEvaluator,
                "activationEvaluator must not be null"
        );
    }

    /**
     * Builds effective Maven models independently for each supplied build context.
     *
     * <p>A failure in one context never aborts or contaminates any other context.
     * Output represents <em>effective Maven models</em>, not resolved transitive
     * dependency graphs.
     */
    public List<ContextEffectiveModelResult> buildForContexts(
            List<BuildFileContent> buildFiles,
            List<MavenBuildContext> contexts
    ) {
        return buildForContextsWithModels(buildFiles, contexts).stream()
                .map(ContextEffectiveModelBundle::result)
                .toList();
    }

    /**
     * Builds context-specific effective Maven models and full
     * {@link EffectivePomModel} snapshots independently for each build context.
     */
    public List<ContextEffectiveModelBundle> buildForContextsWithModels(
            List<BuildFileContent> buildFiles,
            List<MavenBuildContext> contexts
    ) {
        if (contexts == null) {
            throw new IllegalArgumentException("contexts must not be null");
        }
        if (contexts.isEmpty()) {
            return List.of();
        }

        List<ContextEffectiveModelBundle> results = new ArrayList<>(contexts.size());
        for (MavenBuildContext context : contexts) {
            try {
                results.add(buildForContextWithModels(buildFiles, context));
            } catch (Exception e) {
                String contextId = resolveContextId(context);
                String reason = "Failed to build effective Maven model for context '"
                        + contextId + "': " + e.getMessage();
                ContextEffectiveModelResult failed = new ContextEffectiveModelResult(
                        contextId,
                        context,
                        EffectiveModelStatus.FAILED,
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(new DiscoveryDiagnostic(contextId, "ERROR", reason)),
                        Set.of(),
                        Map.of(),
                        Map.of(),
                        reason
                );
                results.add(new ContextEffectiveModelBundle(failed, List.of()));
            }
        }
        return List.copyOf(results);
    }

    /**
     * Builds context-specific effective Maven models for all Maven POMs in
     * {@code buildFiles} using the supplied {@link MavenBuildContext}.
     *
     * <p>Never falls back to the host JVM's system properties.
     */
    public ContextEffectiveModelResult buildForContext(
            List<BuildFileContent> buildFiles,
            MavenBuildContext context
    ) throws IOException {
        return buildForContextWithModels(buildFiles, context).result();
    }

    /**
     * Builds context-specific effective Maven models together with detailed
     * {@link EffectivePomModel} snapshots preserving type, classifier,
     * exclusions, and declared repositories for Maven Resolver graph building.
     */
    public ContextEffectiveModelBundle buildForContextWithModels(
            List<BuildFileContent> buildFiles,
            MavenBuildContext context
    ) throws IOException {
        if (context == null) {
            throw new IllegalArgumentException("MavenBuildContext must not be null");
        }

        String contextId = resolveContextId(context);
        List<BuildFileContent> mavenFiles = buildFiles == null
                ? List.of()
                : buildFiles.stream()
                .filter(file -> file.buildTool() == BuildTool.MAVEN)
                .toList();

        Path temporaryRepository =
                Files.createTempDirectory("upgradeguard-ctx-" + sanitizeForTempPrefix(contextId) + "-");

        try {
            List<BuildFileContent> pomFiles = writeMavenPoms(mavenFiles, temporaryRepository);

            if (pomFiles.isEmpty()) {
                ContextEffectiveModelResult emptyResult = new ContextEffectiveModelResult(
                        contextId,
                        context,
                        EffectiveModelStatus.SUCCESS,
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(new DiscoveryDiagnostic(
                                contextId,
                                "INFO",
                                "No Maven pom.xml files were provided for effective model building."
                        )),
                        Set.of(),
                        Map.of(),
                        Map.of(),
                        null
                );
                return new ContextEffectiveModelBundle(emptyResult, List.of());
            }

            Properties systemProps = buildContextSystemProperties(context);
            Properties userProps = buildContextUserProperties(context);
            ContextAwareProfileSelector profileSelector = new ContextAwareProfileSelector(
                    profileDiscovery,
                    activationEvaluator,
                    context,
                    temporaryRepository
            );

            List<DependencyDeclaration> allDependencies = new ArrayList<>();
            List<ManagedDependency> allManagedDependencies = new ArrayList<>();
            List<ImportedBom> allImportedBoms = new ArrayList<>();
            List<DiscoveryDiagnostic> allDiagnostics = new ArrayList<>();
            Set<String> allActiveProfileIds = new TreeSet<>();
            Map<String, List<String>> activeProfileIdsByPom = new LinkedHashMap<>();
            Map<String, Map<String, String>> effectivePropertiesByPom = new LinkedHashMap<>();
            List<EffectivePomModel> effectivePoms = new ArrayList<>();
            List<String> failedPoms = new ArrayList<>();
            List<String> partialPoms = new ArrayList<>();
            int successCount = 0;

            try (MavenCentralModelResolver resolver = new MavenCentralModelResolver()) {
                for (BuildFileContent buildFile : pomFiles) {
                    Path relativePath = Path.of(buildFile.filePath()).normalize();
                    Path pomFile = temporaryRepository.resolve(relativePath);
                    String sourceFile = normalizeSourcePath(buildFile.filePath());

                    PomContextOutcome outcome = buildPomForContext(
                            pomFile.toFile(),
                            sourceFile,
                            contextId,
                            context,
                            systemProps,
                            userProps,
                            profileSelector,
                            resolver
                    );

                    allDependencies.addAll(outcome.dependencies());
                    allManagedDependencies.addAll(outcome.managedDependencies());
                    allImportedBoms.addAll(outcome.importedBoms());
                    allDiagnostics.addAll(outcome.diagnostics());
                    allActiveProfileIds.addAll(outcome.activeProfileIds());
                    activeProfileIdsByPom.put(sourceFile, outcome.activeProfileIds());
                    if (!outcome.effectiveProperties().isEmpty()) {
                        effectivePropertiesByPom.put(sourceFile, outcome.effectiveProperties());
                    }
                    if (outcome.effectivePom() != null) {
                        effectivePoms.add(outcome.effectivePom());
                    }

                    switch (outcome.status()) {
                        case SUCCESS -> successCount++;
                        case PARTIAL -> partialPoms.add(sourceFile);
                        case FAILED -> failedPoms.add(sourceFile);
                    }
                }
            }

            EffectiveModelStatus overallStatus;
            String failureReason = null;
            if (successCount == pomFiles.size()) {
                overallStatus = EffectiveModelStatus.SUCCESS;
            } else if (successCount == 0 && partialPoms.isEmpty()) {
                overallStatus = EffectiveModelStatus.FAILED;
                failureReason = "Context '" + contextId + "' failed for all POMs: " + failedPoms;
            } else {
                overallStatus = EffectiveModelStatus.PARTIAL;
                failureReason = "Context '" + contextId + "' completed with issues"
                        + (partialPoms.isEmpty() ? "" : "; partial POMs=" + partialPoms)
                        + (failedPoms.isEmpty() ? "" : "; failed POMs=" + failedPoms);
            }

            ContextEffectiveModelResult result = new ContextEffectiveModelResult(
                    contextId,
                    context,
                    overallStatus,
                    allDependencies,
                    allManagedDependencies,
                    deduplicateImportedBoms(allImportedBoms),
                    allDiagnostics,
                    allActiveProfileIds,
                    activeProfileIdsByPom,
                    effectivePropertiesByPom,
                    failureReason
            );
            return new ContextEffectiveModelBundle(result, effectivePoms);
        } finally {
            deleteDirectory(temporaryRepository);
        }
    }

    private PomContextOutcome buildPomForContext(
            File pomFile,
            String sourceFile,
            String contextId,
            MavenBuildContext context,
            Properties systemProps,
            Properties userProps,
            ContextAwareProfileSelector profileSelector,
            MavenCentralModelResolver resolver
    ) {
        DefaultModelBuildingRequest request = new DefaultModelBuildingRequest();
        request.setPomFile(pomFile);
        request.setValidationLevel(ModelBuildingRequest.VALIDATION_LEVEL_MINIMAL);
        request.setSystemProperties(cloneProperties(systemProps));
        request.setUserProperties(cloneProperties(userProps));
        request.setActiveProfileIds(new ArrayList<>(context.explicitlyActiveProfiles()));
        request.setInactiveProfileIds(new ArrayList<>(context.explicitlyInactiveProfiles()));
        request.setModelResolver(resolver);

        DefaultModelBuilder modelBuilder = new DefaultModelBuilderFactory()
                .newInstance()
                .setProfileSelector(profileSelector);

        try {
            ModelBuildingResult result = modelBuilder.build(request);
            return extractPomOutcome(
                    result,
                    sourceFile,
                    contextId,
                    systemProps,
                    userProps,
                    EffectiveModelStatus.SUCCESS,
                    result.getProblems(),
                    null
            );
        } catch (ModelBuildingException e) {
            ModelBuildingResult partialResult = e.getResult();
            if (partialResult == null
                    || (partialResult.getEffectiveModel() == null && partialResult.getRawModel() == null)) {
                List<DiscoveryDiagnostic> diagnostics = new ArrayList<>();
                diagnostics.addAll(convertProblems(sourceFile, contextId, e.getProblems()));
                diagnostics.add(new DiscoveryDiagnostic(
                        sourceFile,
                        "ERROR",
                        "[context=" + contextId + "] Unable to build Maven POM: " + e.getMessage()
                ));
                return new PomContextOutcome(
                        EffectiveModelStatus.FAILED,
                        List.of(),
                        List.of(),
                        List.of(),
                        diagnostics,
                        List.of(),
                        Map.of(),
                        null
                );
            }

            return extractPomOutcome(
                    partialResult,
                    sourceFile,
                    contextId,
                    systemProps,
                    userProps,
                    EffectiveModelStatus.PARTIAL,
                    e.getProblems(),
                    "[context=" + contextId + "] Maven could not build a complete effective model. "
                            + "Dependencies were extracted from a partial model. " + e.getMessage()
            );
        } catch (RuntimeException e) {
            return new PomContextOutcome(
                    EffectiveModelStatus.FAILED,
                    List.of(),
                    List.of(),
                    List.of(),
                    List.of(new DiscoveryDiagnostic(
                            sourceFile,
                            "ERROR",
                            "[context=" + contextId + "] Error evaluating Maven model: " + e.getMessage()
                    )),
                    List.of(),
                    Map.of(),
                    null
            );
        }
    }

    private PomContextOutcome extractPomOutcome(
            ModelBuildingResult result,
            String sourceFile,
            String contextId,
            Properties systemProps,
            Properties userProps,
            EffectiveModelStatus status,
            List<ModelProblem> problems,
            String extraWarning
    ) {
        Model effectiveModel = result.getEffectiveModel();
        Model rawModel = result.getRawModel();
        if (effectiveModel == null) {
            effectiveModel = rawModel;
        }
        if (rawModel == null) {
            rawModel = effectiveModel;
        }

        List<String> modelIds = result.getModelIds() == null ? List.of() : result.getModelIds();
        String currentModelId = modelIds.isEmpty() ? null : modelIds.get(0);
        List<Profile> currentActiveProfiles = currentModelId == null
                ? List.of()
                : safeList(result.getActivePomProfiles(currentModelId));

        List<Profile> allActiveProfiles = new ArrayList<>();
        Set<String> activeProfileIds = new TreeSet<>();
        for (String modelId : modelIds) {
            for (Profile profile : safeList(result.getActivePomProfiles(modelId))) {
                allActiveProfiles.add(profile);
                if (profile.getId() != null && !profile.getId().isBlank()) {
                    activeProfileIds.add(profile.getId());
                }
            }
        }
        for (Profile profile : safeList(result.getActiveExternalProfiles())) {
            allActiveProfiles.add(profile);
            if (profile.getId() != null && !profile.getId().isBlank()) {
                activeProfileIds.add(profile.getId());
            }
        }

        Map<String, String> effectiveProperties = extractEffectiveProperties(effectiveModel);
        Map<String, String> interpolationProps = buildInterpolationProperties(
                effectiveProperties,
                systemProps,
                userProps
        );

        List<DependencyDeclaration> dependencies = convertContextDependencies(
                effectiveModel,
                rawModel,
                currentActiveProfiles,
                sourceFile
        );
        List<ManagedDependency> managedDependencies = convertContextManagedDependencies(
                effectiveModel,
                rawModel,
                currentActiveProfiles,
                result,
                modelIds,
                sourceFile
        );
        List<ImportedBom> importedBoms = convertContextImportedBoms(
                rawModel,
                currentActiveProfiles,
                interpolationProps,
                sourceFile
        );

        List<DiscoveryDiagnostic> diagnostics = new ArrayList<>();
        diagnostics.addAll(convertProblems(sourceFile, contextId, problems));
        if (extraWarning != null) {
            diagnostics.add(new DiscoveryDiagnostic(sourceFile, "WARNING", extraWarning));
        }

        EffectivePomModel effectivePom = buildEffectivePomModel(
                effectiveModel,
                sourceFile,
                dependencies,
                managedDependencies,
                List.copyOf(activeProfileIds),
                status
        );

        return new PomContextOutcome(
                status,
                dependencies,
                managedDependencies,
                importedBoms,
                diagnostics,
                List.copyOf(activeProfileIds),
                effectiveProperties,
                effectivePom
        );
    }

    private EffectivePomModel buildEffectivePomModel(
            Model effectiveModel,
            String sourceFile,
            List<DependencyDeclaration> convertedDependencies,
            List<ManagedDependency> convertedManaged,
            List<String> activeProfileIds,
            EffectiveModelStatus status
    ) {
        List<EffectiveDependencyEntry> depEntries = new ArrayList<>();
        List<Dependency> modelDeps = safeList(effectiveModel.getDependencies());
        for (int i = 0; i < modelDeps.size(); i++) {
            Dependency dep = modelDeps.get(i);
            String originType = i < convertedDependencies.size()
                    ? convertedDependencies.get(i).declarationType()
                    : "UNKNOWN";
            depEntries.add(toEffectiveDependencyEntry(dep, sourceFile, originType));
        }

        List<EffectiveDependencyEntry> managedEntries = new ArrayList<>();
        if (effectiveModel.getDependencyManagement() != null) {
            List<Dependency> modelManaged = safeList(effectiveModel.getDependencyManagement().getDependencies());
            for (int i = 0; i < modelManaged.size(); i++) {
                Dependency dep = modelManaged.get(i);
                String originType = i < convertedManaged.size()
                        ? convertedManaged.get(i).managementSource()
                        : "UNKNOWN";
                managedEntries.add(toEffectiveDependencyEntry(dep, sourceFile, originType));
            }
        }

        List<EffectiveRepository> repos = new ArrayList<>();
        for (Repository repo : safeList(effectiveModel.getRepositories())) {
            RepositoryPolicy releases = repo.getReleases();
            RepositoryPolicy snapshots = repo.getSnapshots();
            repos.add(new EffectiveRepository(
                    repo.getId(),
                    repo.getUrl(),
                    repo.getLayout(),
                    releases == null || releases.isEnabled(),
                    snapshots == null || snapshots.isEnabled()
            ));
        }

        String groupId = effectiveModel.getGroupId();
        if (groupId == null && effectiveModel.getParent() != null) {
            groupId = effectiveModel.getParent().getGroupId();
        }
        String version = effectiveModel.getVersion();
        if (version == null && effectiveModel.getParent() != null) {
            version = effectiveModel.getParent().getVersion();
        }

        return new EffectivePomModel(
                sourceFile,
                groupId,
                effectiveModel.getArtifactId(),
                version,
                effectiveModel.getPackaging(),
                depEntries,
                managedEntries,
                repos,
                activeProfileIds,
                status
        );
    }

    private EffectiveDependencyEntry toEffectiveDependencyEntry(
            Dependency dep,
            String sourceFile,
            String originType
    ) {
        List<DependencyExclusion> exclusions = new ArrayList<>();
        for (Exclusion exclusion : safeList(dep.getExclusions())) {
            exclusions.add(new DependencyExclusion(exclusion.getGroupId(), exclusion.getArtifactId()));
        }
        return new EffectiveDependencyEntry(
                dep.getGroupId(),
                dep.getArtifactId(),
                dep.getVersion(),
                dep.getType(),
                dep.getClassifier(),
                dep.getScope(),
                dep.isOptional(),
                exclusions,
                sourceFile,
                originType
        );
    }

    private List<DependencyDeclaration> convertContextDependencies(
            Model effectiveModel,
            Model rawModel,
            List<Profile> currentActiveProfiles,
            String sourceFile
    ) {
        List<DependencyDeclaration> dependencies = new ArrayList<>();
        List<Dependency> rawDeps = safeList(rawModel.getDependencies());

        for (Dependency dependency : safeList(effectiveModel.getDependencies())) {
            String declarationType;
            if (containsMatchingDependency(rawDeps, dependency)) {
                declarationType = "DIRECT";
            } else if (currentActiveProfiles.stream().anyMatch(profile ->
                    containsMatchingDependency(safeList(profile.getDependencies()), dependency))) {
                declarationType = "PROFILE";
            } else {
                declarationType = "INHERITED";
            }

            dependencies.add(new DependencyDeclaration(
                    dependency.getGroupId(),
                    dependency.getArtifactId(),
                    dependency.getVersion(),
                    dependency.getScope() == null ? "compile" : dependency.getScope(),
                    dependency.isOptional(),
                    sourceFile,
                    declarationType
            ));
        }

        return dependencies;
    }

    private List<ManagedDependency> convertContextManagedDependencies(
            Model effectiveModel,
            Model rawModel,
            List<Profile> currentActiveProfiles,
            ModelBuildingResult result,
            List<String> modelIds,
            String sourceFile
    ) {
        List<ManagedDependency> managedDependencies = new ArrayList<>();
        if (effectiveModel.getDependencyManagement() == null) {
            return managedDependencies;
        }

        List<Dependency> rawManaged = rawModel.getDependencyManagement() == null
                ? List.of()
                : safeList(rawModel.getDependencyManagement().getDependencies());

        boolean hasImportedBom = !convertContextImportedBoms(rawModel, currentActiveProfiles, Map.of(), sourceFile).isEmpty()
                || hasParentImportedBom(result, modelIds);

        for (Dependency dependency : safeList(effectiveModel.getDependencyManagement().getDependencies())) {
            String managementType;
            String managementSource;

            if (containsMatchingDependency(rawManaged, dependency)) {
                managementType = "DIRECT";
                managementSource = "DECLARED";
            } else {
                String matchingProfileId = findManagingProfileId(currentActiveProfiles, dependency);
                if (matchingProfileId != null) {
                    managementType = "PROFILE";
                    managementSource = "PROFILE:" + matchingProfileId;
                } else if (declaredInParentChain(result, modelIds, dependency)) {
                    managementType = "INHERITED";
                    managementSource = "PARENT";
                } else {
                    managementType = "INHERITED";
                    managementSource = hasImportedBom ? "IMPORTED_BOM" : "UNKNOWN";
                }
            }

            managedDependencies.add(new ManagedDependency(
                    dependency.getGroupId(),
                    dependency.getArtifactId(),
                    dependency.getVersion(),
                    dependency.getScope(),
                    dependency.isOptional(),
                    sourceFile,
                    managementType,
                    managementSource
            ));
        }

        return managedDependencies;
    }

    private boolean declaredInParentChain(
            ModelBuildingResult result,
            List<String> modelIds,
            Dependency target
    ) {
        for (int i = 1; i < modelIds.size(); i++) {
            String parentModelId = modelIds.get(i);
            Model parentRaw = result.getRawModel(parentModelId);
            if (parentRaw != null && parentRaw.getDependencyManagement() != null
                    && containsMatchingDependency(
                    safeList(parentRaw.getDependencyManagement().getDependencies()),
                    target
            )) {
                return true;
            }
            for (Profile profile : safeList(result.getActivePomProfiles(parentModelId))) {
                if (profile.getDependencyManagement() != null
                        && containsMatchingDependency(
                        safeList(profile.getDependencyManagement().getDependencies()),
                        target
                )) {
                    return true;
                }
            }
        }
        return false;
    }

    private boolean hasParentImportedBom(ModelBuildingResult result, List<String> modelIds) {
        for (int i = 1; i < modelIds.size(); i++) {
            String parentModelId = modelIds.get(i);
            Model parentRaw = result.getRawModel(parentModelId);
            if (parentRaw != null && containsImportedBom(parentRaw.getDependencyManagement() == null
                    ? List.of()
                    : parentRaw.getDependencyManagement().getDependencies())) {
                return true;
            }
            for (Profile profile : safeList(result.getActivePomProfiles(parentModelId))) {
                if (profile.getDependencyManagement() != null
                        && containsImportedBom(profile.getDependencyManagement().getDependencies())) {
                    return true;
                }
            }
        }
        return false;
    }

    private boolean containsImportedBom(List<Dependency> dependencies) {
        return dependencies.stream()
                .anyMatch(d -> "pom".equals(d.getType()) && "import".equals(d.getScope()));
    }

    private String findManagingProfileId(List<Profile> profiles, Dependency target) {
        for (Profile profile : profiles) {
            if (profile.getDependencyManagement() != null
                    && containsMatchingDependency(
                    safeList(profile.getDependencyManagement().getDependencies()),
                    target
            )) {
                return profile.getId();
            }
        }
        return null;
    }

    private boolean containsMatchingDependency(List<Dependency> candidates, Dependency target) {
        return candidates.stream().anyMatch(candidate -> sameDependency(candidate, target));
    }

    private List<ImportedBom> convertContextImportedBoms(
            Model rawModel,
            List<Profile> currentActiveProfiles,
            Map<String, String> interpolationProps,
            String sourceFile
    ) {
        List<ImportedBom> importedBoms = new ArrayList<>();

        if (rawModel.getDependencyManagement() != null) {
            collectImportedBoms(
                    safeList(rawModel.getDependencyManagement().getDependencies()),
                    interpolationProps,
                    sourceFile,
                    importedBoms
            );
        }

        for (Profile profile : currentActiveProfiles) {
            if (profile.getDependencyManagement() != null) {
                collectImportedBoms(
                        safeList(profile.getDependencyManagement().getDependencies()),
                        interpolationProps,
                        sourceFile,
                        importedBoms
                );
            }
        }

        return importedBoms;
    }

    private void collectImportedBoms(
            List<Dependency> dependencies,
            Map<String, String> interpolationProps,
            String sourceFile,
            List<ImportedBom> target
    ) {
        for (Dependency dependency : dependencies) {
            if ("pom".equals(dependency.getType()) && "import".equals(dependency.getScope())) {
                target.add(new ImportedBom(
                        sourceFile,
                        resolveValue(dependency.getGroupId(), interpolationProps),
                        resolveValue(dependency.getArtifactId(), interpolationProps),
                        resolveValue(dependency.getVersion(), interpolationProps)
                ));
            }
        }
    }

    private List<ImportedBom> deduplicateImportedBoms(List<ImportedBom> boms) {
        return List.copyOf(new LinkedHashSet<>(boms));
    }

    private Map<String, String> extractEffectiveProperties(Model effectiveModel) {
        Properties props = effectiveModel.getProperties();
        if (props == null || props.isEmpty()) {
            return Map.of();
        }
        Map<String, String> sorted = new TreeMap<>();
        for (String name : props.stringPropertyNames()) {
            sorted.put(name, props.getProperty(name));
        }
        return sorted;
    }

    private Map<String, String> buildInterpolationProperties(
            Map<String, String> effectiveProperties,
            Properties systemProps,
            Properties userProps
    ) {
        Map<String, String> merged = new LinkedHashMap<>();
        for (String name : systemProps.stringPropertyNames()) {
            merged.put(name, systemProps.getProperty(name));
        }
        merged.putAll(effectiveProperties);
        // Maven CLI user properties (-D) override POM and system properties.
        for (String name : userProps.stringPropertyNames()) {
            merged.put(name, userProps.getProperty(name));
        }
        return merged;
    }

    private String resolveValue(String value, Map<String, String> properties) {
        if (value == null || properties.isEmpty() || !value.contains("${")) {
            return value;
        }
        String current = value;
        for (int depth = 0; depth < 10 && current.contains("${"); depth++) {
            Matcher matcher = PROPERTY_PATTERN.matcher(current);
            StringBuilder buffer = new StringBuilder();
            boolean changed = false;
            while (matcher.find()) {
                String key = matcher.group(1);
                String replacement = properties.get(key);
                if (replacement != null) {
                    matcher.appendReplacement(buffer, Matcher.quoteReplacement(replacement));
                    changed = true;
                } else {
                    matcher.appendReplacement(buffer, Matcher.quoteReplacement(matcher.group()));
                }
            }
            matcher.appendTail(buffer);
            current = buffer.toString();
            if (!changed) {
                break;
            }
        }
        return current;
    }

    private Properties buildContextSystemProperties(MavenBuildContext context) {
        Properties props = new Properties();
        for (Map.Entry<String, String> entry : context.systemProperties().entrySet()) {
            if (entry.getKey() != null && entry.getValue() != null) {
                props.setProperty(entry.getKey(), entry.getValue());
            }
        }
        putIfAbsent(props, "java.version", context.jdkVersion());
        putIfAbsent(props, "os.name", context.osName());
        putIfAbsent(props, "os.arch", context.osArch());
        putIfAbsent(props, "os.version", context.osVersion());
        return props;
    }

    private Properties buildContextUserProperties(MavenBuildContext context) {
        Properties props = new Properties();
        for (Map.Entry<String, String> entry : context.userProperties().entrySet()) {
            if (entry.getKey() != null && entry.getValue() != null) {
                props.setProperty(entry.getKey(), entry.getValue());
            }
        }
        return props;
    }

    private void putIfAbsent(Properties props, String key, String value) {
        if (value != null && !props.containsKey(key)) {
            props.setProperty(key, value);
        }
    }

    private Properties cloneProperties(Properties source) {
        Properties copy = new Properties();
        for (String name : source.stringPropertyNames()) {
            copy.setProperty(name, source.getProperty(name));
        }
        return copy;
    }

    private List<BuildFileContent> writeMavenPoms(
            List<BuildFileContent> mavenFiles,
            Path temporaryRepository
    ) throws IOException {
        Set<Path> writtenPaths = new HashSet<>();
        List<BuildFileContent> pomFiles = new ArrayList<>();

        for (BuildFileContent buildFile : mavenFiles) {
            Path relativePath = Path.of(buildFile.filePath()).normalize();

            if (relativePath.isAbsolute() || relativePath.startsWith("..")) {
                throw new IOException("Invalid repository file path: " + buildFile.filePath());
            }

            if (relativePath.getFileName() == null
                    || !relativePath.getFileName().toString().equals("pom.xml")) {
                continue;
            }

            if (!writtenPaths.add(relativePath)) {
                throw new IOException("Duplicate Maven POM path: " + relativePath);
            }

            Path destination = temporaryRepository.resolve(relativePath).normalize();
            if (!destination.startsWith(temporaryRepository)) {
                throw new IOException("Invalid Maven POM destination");
            }

            Files.createDirectories(destination.getParent());
            Files.writeString(destination, buildFile.content());
            pomFiles.add(buildFile);
        }

        return pomFiles;
    }

    private List<DiscoveryDiagnostic> convertProblems(
            String sourceFile,
            String contextId,
            List<ModelProblem> problems
    ) {
        if (problems == null || problems.isEmpty()) {
            return List.of();
        }
        List<DiscoveryDiagnostic> diagnostics = new ArrayList<>(problems.size());
        for (ModelProblem problem : problems) {
            diagnostics.add(new DiscoveryDiagnostic(
                    sourceFile,
                    problem.getSeverity().name(),
                    "[context=" + contextId + "] " + problem.getMessage()
            ));
        }
        return diagnostics;
    }

    private String resolveContextId(MavenBuildContext context) {
        if (context == null || context.contextId() == null || context.contextId().isBlank()) {
            return "unnamed-context";
        }
        return context.contextId().trim();
    }

    private String normalizeSourcePath(String filePath) {
        return Path.of(filePath).normalize().toString().replace('\\', '/');
    }

    private String sanitizeForTempPrefix(String value) {
        String sanitized = value.replaceAll("[^A-Za-z0-9._-]", "_");
        return sanitized.length() > 32 ? sanitized.substring(0, 32) : sanitized;
    }

    private <T> List<T> safeList(List<T> list) {
        return list == null ? List.of() : list;
    }

    private record PomContextOutcome(
            EffectiveModelStatus status,
            List<DependencyDeclaration> dependencies,
            List<ManagedDependency> managedDependencies,
            List<ImportedBom> importedBoms,
            List<DiscoveryDiagnostic> diagnostics,
            List<String> activeProfileIds,
            Map<String, String> effectiveProperties,
            EffectivePomModel effectivePom
    ) {
    }

    // =========================================================================
    // Existing non-context-aware methods retained for backward compatibility.
    // =========================================================================

    public List<DependencyDeclaration> build(
            List<BuildFileContent> buildFiles
    ) throws IOException {

        Path temporaryRepository =
                Files.createTempDirectory("upgradeguard-repository-");

        try {
            List<BuildFileContent> mavenFiles = buildFiles.stream()
                    .filter(file -> file.buildTool() == BuildTool.MAVEN)
                    .toList();

            List<BuildFileContent> pomFiles = writeMavenPoms(mavenFiles, temporaryRepository);

            List<DependencyDeclaration> allDependencies =
                    new ArrayList<>();

            try (MavenCentralModelResolver resolver =
                         new MavenCentralModelResolver()) {

                for (BuildFileContent buildFile : pomFiles) {
                    Path relativePath = Path.of(buildFile.filePath()).normalize();
                    Path pomFile = temporaryRepository.resolve(relativePath);

                    List<DependencyDeclaration> dependencies =
                            buildPom(
                                    pomFile.toFile(),
                                    buildFile.filePath(),
                                    resolver
                            );

                    allDependencies.addAll(dependencies);
                }
            }

            return allDependencies;

        } finally {
            deleteDirectory(temporaryRepository);
        }
    }

    // Retained for individual POM tests and standalone parsing.
    public List<DependencyDeclaration> build(
            String xmlContent,
            String sourceFile
    ) throws IOException {

        File temporaryPom = File.createTempFile(
                "upgradeguard-",
                ".pom"
        );

        try {
            Files.writeString(temporaryPom.toPath(), xmlContent);

            try (MavenCentralModelResolver resolver =
                         new MavenCentralModelResolver()) {

                return buildPom(
                        temporaryPom,
                        sourceFile,
                        resolver
                );
            }

        } finally {
            Files.deleteIfExists(temporaryPom.toPath());
        }
    }

    private List<DependencyDeclaration> buildPom(
            File pomFile,
            String sourceFile,
            MavenCentralModelResolver resolver
    ) throws IOException {

        DefaultModelBuildingRequest request =
                new DefaultModelBuildingRequest();

        request.setPomFile(pomFile);

        request.setValidationLevel(
                ModelBuildingRequest.VALIDATION_LEVEL_MINIMAL
        );

        request.setSystemProperties(System.getProperties());
        request.setModelResolver(resolver);

        try {
            ModelBuildingResult result =
                    new DefaultModelBuilderFactory()
                            .newInstance()
                            .build(request);

            return convertDependencies(
                    result.getEffectiveModel(),
                    result.getRawModel(),
                    sourceFile
            );

        } catch (ModelBuildingException e) {

            ModelBuildingResult partialResult = e.getResult();

            if (partialResult == null) {
                throw new IOException(
                        "Unable to build Maven POM: " + sourceFile,
                        e
                );
            }

            Model effectiveModel = partialResult.getEffectiveModel();
            Model rawModel = partialResult.getRawModel();

            if (effectiveModel == null) {
                effectiveModel = rawModel;
            }

            if (rawModel == null) {
                rawModel = effectiveModel;
            }

            if (effectiveModel == null) {
                throw new IOException(
                        "Unable to extract dependencies from Maven POM: "
                                + sourceFile,
                        e
                );
            }

            return convertDependencies(
                    effectiveModel,
                    rawModel,
                    sourceFile
            );
        }
    }

    private List<DependencyDeclaration> convertDependencies(
            Model effectiveModel,
            Model rawModel,
            String sourceFile
    ) {

        List<DependencyDeclaration> dependencies =
                new ArrayList<>();

        for (Dependency dependency : effectiveModel.getDependencies()) {

            boolean declaredInCurrentPom =
                    rawModel.getDependencies().stream()
                            .anyMatch(rawDependency ->
                                    sameDependency(
                                            rawDependency,
                                            dependency
                                    )
                            );

            dependencies.add(
                    new DependencyDeclaration(
                            dependency.getGroupId(),
                            dependency.getArtifactId(),
                            dependency.getVersion(),
                            dependency.getScope() == null
                                    ? "compile"
                                    : dependency.getScope(),
                            dependency.isOptional(),
                            sourceFile,
                            declaredInCurrentPom
                                    ? "DIRECT"
                                    : "INHERITED"
                    )
            );
        }

        return dependencies;
    }

    private List<ManagedDependency> convertManagedDependencies(
            ModelBuildingResult result,
            String sourceFile
    ) {
        Model effectiveModel = result.getEffectiveModel();
        Model rawModel = result.getRawModel();

        List<ManagedDependency> managedDependencies =
                new ArrayList<>();

        if (effectiveModel.getDependencyManagement() == null) {
            return managedDependencies;
        }

        List<Dependency> rawManagedDependencies =
                rawModel.getDependencyManagement() == null
                        ? List.of()
                        : rawModel.getDependencyManagement().getDependencies();

        for (Dependency dependency :
                effectiveModel.getDependencyManagement().getDependencies()) {

            boolean declaredInCurrentPom =
                    rawManagedDependencies.stream()
                            .anyMatch(rawDependency ->
                                    sameDependency(rawDependency, dependency)
                            );

            managedDependencies.add(
                    new ManagedDependency(
                            dependency.getGroupId(),
                            dependency.getArtifactId(),
                            dependency.getVersion(),
                            dependency.getScope(),
                            dependency.isOptional(),
                            sourceFile,
                            declaredInCurrentPom
                                    ? "DIRECT"
                                    : "INHERITED",
                            "UNKNOWN"
                    )
            );
        }

        return managedDependencies;
    }

    private List<ImportedBom> convertImportedBoms(
            Model rawModel,
            String sourceFile
    ) {
        List<ImportedBom> importedBoms = new ArrayList<>();

        if (rawModel.getDependencyManagement() == null) {
            return importedBoms;
        }

        for (Dependency dependency :
                rawModel.getDependencyManagement().getDependencies()) {

            if ("pom".equals(dependency.getType())
                    && "import".equals(dependency.getScope())) {

                importedBoms.add(
                        new ImportedBom(
                                sourceFile,
                                dependency.getGroupId(),
                                dependency.getArtifactId(),
                                dependency.getVersion()
                        )
                );
            }
        }

        return importedBoms;
    }

    private boolean sameDependency(
            Dependency first,
            Dependency second
    ) {
        return Objects.equals(
                first.getGroupId(),
                second.getGroupId()
        )
                && Objects.equals(
                first.getArtifactId(),
                second.getArtifactId()
        )
                && Objects.equals(
                first.getType(),
                second.getType()
        )
                && Objects.equals(
                first.getClassifier(),
                second.getClassifier()
        );
    }

    private void deleteDirectory(Path directory) throws IOException {

        if (!Files.exists(directory)) {
            return;
        }

        try (Stream<Path> paths = Files.walk(directory)) {
            for (Path path : paths.sorted(
                    Comparator.reverseOrder()
            ).toList()) {
                Files.deleteIfExists(path);
            }
        }
    }

    public DependencyDiscoveryResult buildWithDiagnostics(
            List<BuildFileContent> buildFiles
    ) throws IOException {

        Path temporaryRepository =
                Files.createTempDirectory("upgradeguard-repository-");

        try {
            List<BuildFileContent> mavenFiles = buildFiles.stream()
                    .filter(file -> file.buildTool() == BuildTool.MAVEN)
                    .toList();

            List<BuildFileContent> pomFiles = writeMavenPoms(mavenFiles, temporaryRepository);

            List<DependencyDeclaration> allDependencies =
                    new ArrayList<>();

            List<DiscoveryDiagnostic> allDiagnostics =
                    new ArrayList<>();
            List<ManagedDependency> allManagedDependencies =
                    new ArrayList<>();
            List<ImportedBom> allImportedBoms =
                    new ArrayList<>();
            try (MavenCentralModelResolver resolver =
                         new MavenCentralModelResolver()) {

                for (BuildFileContent buildFile : pomFiles) {
                    Path relativePath = Path.of(buildFile.filePath()).normalize();
                    Path pomFile = temporaryRepository.resolve(relativePath);

                    try {
                        DependencyDiscoveryResult pomResult =
                                buildPomWithDiagnostics(
                                        pomFile.toFile(),
                                        buildFile.filePath(),
                                        resolver
                                );

                        allDependencies.addAll(pomResult.dependencies());
                        allDiagnostics.addAll(pomResult.diagnostics());
                        allManagedDependencies.addAll(pomResult.managedDependencies());
                        allImportedBoms.addAll(
                                pomResult.importedBoms()
                        );
                    } catch (IOException e) {

                        allDiagnostics.add(
                                new DiscoveryDiagnostic(
                                        buildFile.filePath(),
                                        "ERROR",
                                        e.getMessage()
                                )
                        );
                    }
                }
            }

            return new DependencyDiscoveryResult(
                    List.copyOf(allDependencies),
                    List.copyOf(allDiagnostics),
                    List.copyOf(allManagedDependencies),
                    List.copyOf(allImportedBoms)
            );

        } finally {
            deleteDirectory(temporaryRepository);
        }
    }

    private DependencyDiscoveryResult buildPomWithDiagnostics(
            File pomFile,
            String sourceFile,
            MavenCentralModelResolver resolver
    ) throws IOException {

        DefaultModelBuildingRequest request =
                new DefaultModelBuildingRequest();

        request.setPomFile(pomFile);

        request.setValidationLevel(
                ModelBuildingRequest.VALIDATION_LEVEL_MINIMAL
        );

        request.setSystemProperties(System.getProperties());
        request.setModelResolver(resolver);

        try {
            ModelBuildingResult result =
                    new DefaultModelBuilderFactory()
                            .newInstance()
                            .build(request);

            List<DependencyDeclaration> dependencies =
                    convertDependencies(
                            result.getEffectiveModel(),
                            result.getRawModel(),
                            sourceFile
                    );
            List<ManagedDependency> managedDependencies =
                    convertManagedDependencies(
                            result,
                            sourceFile
                    );
            List<ImportedBom> importedBoms =
                    convertImportedBoms(
                            result.getRawModel(),
                            sourceFile
                    );

            return new DependencyDiscoveryResult(
                    dependencies,
                    List.of(),
                    managedDependencies,
                    importedBoms
            );

        } catch (ModelBuildingException e) {

            ModelBuildingResult partialResult = e.getResult();

            if (partialResult == null) {
                throw new IOException(
                        "Unable to build Maven POM: " + sourceFile,
                        e
                );
            }

            Model effectiveModel = partialResult.getEffectiveModel();
            Model rawModel = partialResult.getRawModel();

            if (effectiveModel == null) {
                effectiveModel = rawModel;
            }

            if (rawModel == null) {
                rawModel = effectiveModel;
            }

            if (effectiveModel == null) {
                throw new IOException(
                        "Unable to extract dependencies from Maven POM: "
                                + sourceFile,
                        e
                );
            }

            List<DependencyDeclaration> dependencies =
                    convertDependencies(
                            effectiveModel,
                            rawModel,
                            sourceFile
                    );
            List<ManagedDependency> managedDependencies =
                    convertManagedDependencies(
                            partialResult,
                            sourceFile
                    );

            List<ImportedBom> importedBoms =
                    convertImportedBoms(
                            rawModel,
                            sourceFile
                    );
            DiscoveryDiagnostic diagnostic =
                    new DiscoveryDiagnostic(
                            sourceFile,
                            "WARNING",
                            "Maven could not build a complete effective model. "
                                    + "Dependencies were extracted from a partial model. "
                                    + e.getMessage()
                    );

            return new DependencyDiscoveryResult(
                    dependencies,
                    List.of(diagnostic),
                    managedDependencies,
                    importedBoms
            );
        }
    }
}
