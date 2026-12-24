package com.upgradeguard.dependency.discovery;

import org.apache.maven.model.Profile;
import org.apache.maven.model.building.ModelProblem;
import org.apache.maven.model.building.ModelProblemCollector;
import org.apache.maven.model.building.ModelProblemCollectorRequest;
import org.apache.maven.model.profile.ProfileActivationContext;
import org.apache.maven.model.profile.ProfileSelector;

import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Adapts {@link MavenProfileActivationEvaluator} to Maven's
 * {@link ProfileSelector} hook inside {@code DefaultModelBuilder}.
 *
 * <p>This provides a single source of truth for profile activation across
 * build-context generation and effective model building, avoiding host-OS
 * {@code File.pathSeparator} leakage from Maven's static {@code Os.isFamily}
 * and honoring separate Maven {@code userProperties} and {@code systemProperties}
 * precedence.
 */
final class ContextAwareProfileSelector implements ProfileSelector {

    private final MavenProfileDiscovery profileDiscovery;
    private final MavenProfileActivationEvaluator activationEvaluator;
    private final MavenBuildContext context;
    private final Path temporaryRepository;

    ContextAwareProfileSelector(
            MavenProfileDiscovery profileDiscovery,
            MavenProfileActivationEvaluator activationEvaluator,
            MavenBuildContext context,
            Path temporaryRepository
    ) {
        this.profileDiscovery = profileDiscovery;
        this.activationEvaluator = activationEvaluator;
        this.context = context;
        this.temporaryRepository = temporaryRepository.toAbsolutePath().normalize();
    }

    @Override
    public List<Profile> getActiveProfiles(
            Collection<Profile> profiles,
            ProfileActivationContext activationContext,
            ModelProblemCollector problems
    ) {
        if (profiles == null || profiles.isEmpty()) {
            return List.of();
        }

        String sourceFile = resolveSourceFile(activationContext);
        boolean isLocalPom = sourceFile != null;
        String effectiveSourceFile = isLocalPom ? sourceFile : "external/pom.xml";

        List<MavenProfileDefinition> definitions = new ArrayList<>(profiles.size());
        Map<String, List<Profile>> profilesById = new LinkedHashMap<>();

        for (Profile profile : profiles) {
            try {
                MavenProfileDefinition rawDefinition =
                        profileDiscovery.toDefinition(profile, effectiveSourceFile);
                MavenProfileDefinition definition = isLocalPom
                        ? rebaseInterpolatedFileConditions(rawDefinition)
                        : rawDefinition;
                definitions.add(definition);
                profilesById.computeIfAbsent(definition.profileId(), k -> new ArrayList<>())
                        .add(profile);
            } catch (IOException e) {
                problems.add(new ModelProblemCollectorRequest(
                        ModelProblem.Severity.ERROR,
                        ModelProblem.Version.BASE
                ).setMessage(e.getMessage()).setException(e));
            }
        }

        if (definitions.isEmpty()) {
            return List.of();
        }

        Map<String, String> systemProps = activationContext.getSystemProperties() == null
                ? context.systemProperties()
                : activationContext.getSystemProperties();
        Map<String, String> userProps = activationContext.getUserProperties() == null
                ? context.userProperties()
                : activationContext.getUserProperties();

        MavenBuildContext evalContext = new MavenBuildContext(
                context.contextId(),
                context.jdkVersion() != null ? context.jdkVersion() : systemProps.get("java.version"),
                context.osName() != null ? context.osName() : systemProps.get("os.name"),
                context.osFamily(),
                context.osArch() != null ? context.osArch() : systemProps.get("os.arch"),
                context.osVersion() != null ? context.osVersion() : systemProps.get("os.version"),
                systemProps,
                userProps,
                isLocalPom ? context.projectDirectory() : null,
                Set.copyOf(activationContext.getActiveProfileIds()),
                Set.copyOf(activationContext.getInactiveProfileIds()),
                Set.of(),
                Set.of(),
                context.origin()
        );

        Set<MavenProfileDefinition> activeDefinitions =
                activationEvaluator.evaluate(definitions, evalContext);

        List<Profile> activeProfiles = new ArrayList<>();
        for (Map.Entry<String, List<Profile>> entry : profilesById.entrySet()) {
            String profileId = entry.getKey();
            boolean isActive = activeDefinitions.stream()
                    .anyMatch(d -> d.profileId().equals(profileId));
            if (isActive) {
                activeProfiles.addAll(entry.getValue());
            }
        }

        return activeProfiles;
    }

    private String resolveSourceFile(ProfileActivationContext activationContext) {
        if (activationContext == null) {
            return null;
        }
        File projectDirFile = activationContext.getProjectDirectory();
        if (projectDirFile == null) {
            return null;
        }
        Path projectDir = projectDirFile.toPath().toAbsolutePath().normalize();
        if (!projectDir.startsWith(temporaryRepository)) {
            return null;
        }
        Path relative = temporaryRepository.relativize(projectDir);
        String relativeStr = relative.toString().replace('\\', '/');
        if (relativeStr.isEmpty() || ".".equals(relativeStr)) {
            return "pom.xml";
        }
        return relativeStr + "/pom.xml";
    }

    /**
     * {@code DefaultModelBuilder} interpolates {@code <file><exists|missing>}
     * against the temp POM directory before invoking {@link ProfileSelector}.
     * Rebase any path under {@code temporaryRepository} back onto the caller's
     * real {@code projectDirectory} so file-based activation checks the actual
     * project tree rather than the POM-only temp copy.
     */
    private MavenProfileDefinition rebaseInterpolatedFileConditions(
            MavenProfileDefinition definition
    ) {
        if (context.projectDirectory() == null) {
            return definition;
        }
        String rebasedExists = rebasePathIfInTempRepo(definition.fileExists());
        String rebasedMissing = rebasePathIfInTempRepo(definition.fileMissing());
        if (rebasedExists == definition.fileExists() && rebasedMissing == definition.fileMissing()) {
            return definition;
        }
        return new MavenProfileDefinition(
                definition.sourceFile(),
                definition.profileId(),
                definition.activationPresent(),
                definition.activeByDefault(),
                definition.jdk(),
                definition.osName(),
                definition.osFamily(),
                definition.osArch(),
                definition.osVersion(),
                definition.propertyName(),
                definition.propertyValue(),
                definition.propertyNameNegated(),
                definition.propertyValueNegated(),
                rebasedExists,
                rebasedMissing
        );
    }

    private String rebasePathIfInTempRepo(String rawPath) {
        if (rawPath == null || rawPath.isEmpty() || rawPath.contains("${")) {
            return rawPath;
        }
        try {
            Path parsed = Path.of(rawPath);
            if (!parsed.isAbsolute()) {
                return rawPath;
            }
            Path normalized = parsed.toAbsolutePath().normalize();
            if (!normalized.startsWith(temporaryRepository)) {
                return rawPath;
            }
            Path relative = temporaryRepository.relativize(normalized);
            return context.projectDirectory().toAbsolutePath().normalize().resolve(relative).toString();
        } catch (RuntimeException e) {
            return rawPath;
        }
    }
}
