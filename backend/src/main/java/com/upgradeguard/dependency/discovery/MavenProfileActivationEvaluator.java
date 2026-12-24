package com.upgradeguard.dependency.discovery;

import org.apache.maven.artifact.versioning.DefaultArtifactVersion;
import org.springframework.stereotype.Component;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Evaluates Maven profile activation conditions aligned with Maven 3.9.11
 * {@code DefaultProfileSelector} and its built-in activators.
 *
 * <p>Known limitations:
 * <ul>
 *   <li>{@link MavenBuildContext#userProperties()} takes precedence over
 *       {@link MavenBuildContext#systemProperties()}, matching Maven 3.9.11
 *       {@code PropertyProfileActivator}.</li>
 *   <li>File activation interpolates {@code ${project.basedir}}, user properties,
 *       and system properties, but does not yet resolve {@code ${env.*}} or
 *       POM-defined properties.</li>
 *   <li>OS version regex activation follows Maven 3.9.11 ({@code regex:}
 *       matched against lowercased {@code os.version}); {@code !regex:} is not
 *       supported by Maven 3.9.11 and is therefore not treated as negated regex.</li>
 *   <li>OS family matching follows Maven's family rules using the <em>target</em>
 *       OS's path separator rather than the host JVM's {@code File.pathSeparator}
 *       (Maven 3.9.11's {@code Os.isFamily} leaks the host separator, which breaks
 *       cross-OS evaluation such as Linux contexts analyzed on Windows).</li>
 *   <li>Single-element JDK ranges like {@code [21.0.8]} return {@code false}
 *       to match Maven 3.9.11's {@code JdkVersionProfileActivator} (which leaves
 *       the trailing {@code ]} before parsing and catches {@code NumberFormatException});
 *       use {@code [21.0.8,21.0.8]} for an exact range match.</li>
 * </ul>
 */
@Component
public class MavenProfileActivationEvaluator {

    public Set<MavenProfileDefinition> evaluate(
            List<MavenProfileDefinition> profiles,
            MavenBuildContext context
    ) {
        Set<MavenProfileDefinition> activeProfiles = new LinkedHashSet<>();

        Map<String, List<MavenProfileDefinition>> profilesByPom =
                profiles.stream().collect(
                        Collectors.groupingBy(
                                MavenProfileDefinition::sourceFile,
                                LinkedHashMap::new,
                                Collectors.toList()
                        )
                );

        for (List<MavenProfileDefinition> pomProfiles : profilesByPom.values()) {
            List<MavenProfileDefinition> defaultProfiles = new ArrayList<>();
            boolean anotherProfileActive = false;

            for (MavenProfileDefinition profile : pomProfiles) {
                if (context.explicitlyInactiveProfiles().contains(profile.profileId())) {
                    continue;
                }

                if (context.explicitlyActiveProfiles().contains(profile.profileId())) {
                    activeProfiles.add(profile);
                    anotherProfileActive = true;
                    continue;
                }

                if (!profile.activationPresent()) {
                    continue;
                }

                if (profile.activeByDefault()) {
                    defaultProfiles.add(profile);
                }

                if (matchesActivation(profile, context)) {
                    activeProfiles.add(profile);
                    anotherProfileActive = true;
                }
            }

            if (!anotherProfileActive) {
                for (MavenProfileDefinition profile : defaultProfiles) {
                    if (!context.explicitlyInactiveProfiles().contains(profile.profileId())) {
                        activeProfiles.add(profile);
                    }
                }
            }
        }

        return Set.copyOf(activeProfiles);
    }

    private boolean matchesActivation(
            MavenProfileDefinition profile,
            MavenBuildContext context
    ) {
        boolean hasCondition =
                profile.jdk() != null
                        || profile.osName() != null
                        || profile.osFamily() != null
                        || profile.osArch() != null
                        || profile.osVersion() != null
                        || profile.propertyName() != null
                        || (profile.fileExists() != null && !profile.fileExists().isEmpty())
                        || (profile.fileMissing() != null && !profile.fileMissing().isEmpty());

        if (!hasCondition) {
            return false;
        }

        return matchesJdk(profile.jdk(), context.jdkVersion())
                && matchesOs(profile, context)
                && matchesProperty(profile, context)
                && matchesFiles(profile, context);
    }

    private boolean matchesJdk(
            String expected,
            String actual
    ) {
        if (expected == null) {
            return true;
        }

        if (actual == null || actual.isEmpty()) {
            return false;
        }

        if (expected.startsWith("!")) {
            return !actual.startsWith(expected.substring(1));
        }

        if (!expected.startsWith("[") && !expected.startsWith("(")) {
            return actual.startsWith(expected);
        }

        return matchesJdkRange(expected, actual);
    }

    private boolean matchesJdkRange(
            String range,
            String actual
    ) {
        try {
            if (range.length() < 3) {
                throw new IllegalArgumentException(
                        "Invalid JDK version range: " + range
                );
            }

            char first = range.charAt(0);
            char last = range.charAt(range.length() - 1);
            String contents = range.substring(1, range.length() - 1);

            if (!contents.contains(",")) {
                if (first != '[' || last != ']') {
                    throw new IllegalArgumentException(
                            "Invalid exact JDK version range: " + range
                    );
                }

                // Matches Maven 3.9.11 JdkVersionProfileActivator: single-element
                // ranges without a comma fail to strip ']' and evaluate to false.
                return false;
            }

            String[] bounds = contents.split(",", -1);
            if (bounds.length != 2) {
                throw new IllegalArgumentException(
                        "Invalid JDK version range: " + range
                );
            }

            String lower = bounds[0].trim();
            String upper = bounds[1].trim();
            DefaultArtifactVersion actualVersion = new DefaultArtifactVersion(actual);

            if (!lower.isEmpty()) {
                int comparison = actualVersion.compareTo(new DefaultArtifactVersion(lower));
                if (comparison < 0 || (comparison == 0 && first == '(')) {
                    return false;
                }
            }

            if (!upper.isEmpty()) {
                int comparison = actualVersion.compareTo(new DefaultArtifactVersion(upper));
                if (comparison > 0 || (comparison == 0 && last == ')')) {
                    return false;
                }
            }

            return true;
        } catch (RuntimeException e) {
            throw new IllegalArgumentException(
                    "Unable to evaluate JDK version range: " + range,
                    e
            );
        }
    }

    private boolean matchesOs(
            MavenProfileDefinition profile,
            MavenBuildContext context
    ) {
        return matchesOsFamily(profile.osFamily(), context)
                && matchesOsExactValue(profile.osName(), context.osName())
                && matchesOsExactValue(profile.osArch(), context.osArch())
                && matchesOsVersion(profile.osVersion(), context.osVersion());
    }

    private boolean matchesOsFamily(
            String expected,
            MavenBuildContext context
    ) {
        if (expected == null) {
            return true;
        }

        String normalizedExpected = expected.toLowerCase(Locale.ENGLISH);
        boolean negated = normalizedExpected.startsWith("!");
        String family = negated ? normalizedExpected.substring(1) : normalizedExpected;

        boolean matches;
        if (context.osName() != null && !context.osName().isEmpty()) {
            String normalizedOsName = context.osName().toLowerCase(Locale.ENGLISH);
            matches = matchesTargetOsFamily(family, normalizedOsName);
        } else if (context.osFamily() != null && !context.osFamily().isEmpty()) {
            matches = family.equals(context.osFamily().toLowerCase(Locale.ENGLISH));
        } else {
            return false;
        }

        return negated != matches;
    }

    /**
     * Host-independent port of Maven's {@code org.apache.maven.utils.Os.isFamily}
     * rules, deriving the logical path separator from the target OS name instead
     * of the host JVM's {@code File.pathSeparator}.
     */
    static boolean matchesTargetOsFamily(String family, String normalizedOsName) {
        if (family == null || normalizedOsName == null || normalizedOsName.isEmpty()) {
            return false;
        }

        boolean isWindows = normalizedOsName.contains("windows");
        boolean isWin9x = isWindows
                && (normalizedOsName.contains("95")
                || normalizedOsName.contains("98")
                || normalizedOsName.contains("me")
                || normalizedOsName.contains("ce"));
        boolean isOs2 = normalizedOsName.contains("os/2");
        boolean isNetware = normalizedOsName.contains("netware");
        boolean isMac = normalizedOsName.contains("mac") || normalizedOsName.contains("darwin");
        boolean isOpenVms = normalizedOsName.contains("openvms");
        boolean isDosLiteral = normalizedOsName.contains("dos");
        boolean isUnixLike = normalizedOsName.contains("linux")
                || normalizedOsName.contains("unix")
                || normalizedOsName.contains("bsd")
                || normalizedOsName.contains("aix")
                || normalizedOsName.contains("sunos")
                || normalizedOsName.contains("solaris")
                || normalizedOsName.contains("hp-ux")
                || normalizedOsName.contains("irix")
                || normalizedOsName.contains("darwin")
                || normalizedOsName.contains("mac os x");

        boolean usesSemicolonSeparator = isWindows || isOs2 || isNetware || isDosLiteral;
        boolean usesColonSeparator = !usesSemicolonSeparator && (isUnixLike || isMac);

        return switch (family) {
            case "windows" -> isWindows;
            case "win9x" -> isWin9x;
            case "winnt" -> isWindows && !isWin9x;
            case "os/2" -> isOs2;
            case "netware" -> isNetware;
            case "dos" -> usesSemicolonSeparator && !isNetware && !isWindows;
            case "mac" -> isMac;
            case "tandem" -> normalizedOsName.contains("nonstop_kernel");
            case "unix" -> usesColonSeparator && !isOpenVms
                    && (!isMac || normalizedOsName.endsWith("x") || normalizedOsName.contains("darwin"));
            case "z/os" -> normalizedOsName.contains("z/os") || normalizedOsName.contains("os/390");
            case "os/400" -> normalizedOsName.contains("os/400");
            case "openvms" -> isOpenVms;
            default -> false;
        };
    }

    private boolean matchesOsExactValue(
            String expected,
            String actual
    ) {
        if (expected == null) {
            return true;
        }

        if (actual == null) {
            return false;
        }

        String normalizedExpected = expected.toLowerCase(Locale.ENGLISH);
        boolean negated = normalizedExpected.startsWith("!");
        String value = negated ? normalizedExpected.substring(1) : normalizedExpected;

        boolean matches = actual.toLowerCase(Locale.ENGLISH).equals(value);
        return negated != matches;
    }

    private boolean matchesOsVersion(
            String expected,
            String actual
    ) {
        if (expected == null) {
            return true;
        }

        if (actual == null) {
            return false;
        }

        // Maven lowercases os.version before matching exact strings or regex:.
        String normalizedActual = actual.toLowerCase(Locale.ENGLISH);
        boolean negated = false;
        boolean matches;

        if (expected.startsWith("regex:")) {
            matches = normalizedActual.matches(expected.substring("regex:".length()));
        } else {
            String value = expected;
            if (value.startsWith("!")) {
                negated = true;
                value = value.substring(1);
            }
            matches = normalizedActual.equals(value.toLowerCase(Locale.ENGLISH));
        }

        return negated != matches;
    }

    private boolean matchesProperty(
            MavenProfileDefinition profile,
            MavenBuildContext context
    ) {
        if (profile.propertyName() == null) {
            return true;
        }

        boolean nameNegated = profile.propertyNameNegated()
                || profile.propertyName().startsWith("!");
        String propertyName = profile.propertyName().startsWith("!")
                ? profile.propertyName().substring(1)
                : profile.propertyName();

        if (propertyName.isEmpty()) {
            return false;
        }

        // Matches Maven 3.9.11 PropertyProfileActivator: userProperties take
        // precedence over systemProperties (a non-null empty string in
        // userProperties shadows a value in systemProperties).
        String actualValue = context.userProperties().get(propertyName);
        if (actualValue == null) {
            actualValue = context.systemProperties().get(propertyName);
        }
        String rawExpectedValue = profile.propertyValue();

        // Matches Maven 3.9.11 PropertyProfileActivator: a non-empty <value>
        // takes precedence over name negation.
        if (rawExpectedValue != null && !rawExpectedValue.isEmpty()) {
            boolean valueNegated = profile.propertyValueNegated()
                    || rawExpectedValue.startsWith("!");
            String expectedValue = rawExpectedValue.startsWith("!")
                    ? rawExpectedValue.substring(1)
                    : rawExpectedValue;
            boolean matches = expectedValue.equals(actualValue);
            return valueNegated != matches;
        }

        boolean present = actualValue != null && !actualValue.isEmpty();
        return nameNegated != present;
    }

    private boolean matchesFiles(
            MavenProfileDefinition profile,
            MavenBuildContext context
    ) {
        boolean hasExists = profile.fileExists() != null && !profile.fileExists().isEmpty();
        boolean hasMissing = profile.fileMissing() != null && !profile.fileMissing().isEmpty();

        if (!hasExists && !hasMissing) {
            return true;
        }

        if (context.projectDirectory() == null) {
            return false;
        }

        // Matches Maven 3.9.11 FileProfileActivator: <exists> is checked first;
        // <missing> is only evaluated when <exists> is absent/empty.
        if (hasExists) {
            Path existsPath = resolveFilePath(
                    profile.fileExists(),
                    profile.sourceFile(),
                    context
            );
            return Files.exists(existsPath);
        }

        Path missingPath = resolveFilePath(
                profile.fileMissing(),
                profile.sourceFile(),
                context
        );
        return !Files.exists(missingPath);
    }

    private Path resolveFilePath(
            String expression,
            String sourceFile,
            MavenBuildContext context
    ) {
        Path pomBaseDirectory = resolvePomBaseDirectory(sourceFile, context.projectDirectory());

        String resolved = expression.replace(
                "${project.basedir}",
                pomBaseDirectory.toString()
        );

        // User properties take precedence over system properties during interpolation.
        for (Map.Entry<String, String> entry : context.userProperties().entrySet()) {
            resolved = resolved.replace(
                    "${" + entry.getKey() + "}",
                    entry.getValue()
            );
        }

        for (Map.Entry<String, String> entry : context.systemProperties().entrySet()) {
            resolved = resolved.replace(
                    "${" + entry.getKey() + "}",
                    entry.getValue()
            );
        }

        if (resolved.contains("${")) {
            throw new IllegalArgumentException(
                    "Unsupported or unresolved file activation expression: " + resolved
            );
        }

        Path path = Path.of(resolved);
        if (!path.isAbsolute()) {
            path = pomBaseDirectory.resolve(path);
        }

        return path.normalize();
    }

    private Path resolvePomBaseDirectory(String sourceFile, Path projectDirectory) {
        Path rootDir = projectDirectory.toAbsolutePath().normalize();
        if (sourceFile == null || sourceFile.isBlank()) {
            return rootDir;
        }

        Path normalizedSource;
        try {
            normalizedSource = Path.of(sourceFile).normalize();
        } catch (RuntimeException e) {
            return rootDir;
        }

        if (normalizedSource.isAbsolute() || normalizedSource.startsWith("..")) {
            return rootDir;
        }

        Path parent = normalizedSource.getParent();
        if (parent == null) {
            return rootDir;
        }

        Path candidate = rootDir.resolve(parent).normalize();
        return candidate.startsWith(rootDir) ? candidate : rootDir;
    }
}
