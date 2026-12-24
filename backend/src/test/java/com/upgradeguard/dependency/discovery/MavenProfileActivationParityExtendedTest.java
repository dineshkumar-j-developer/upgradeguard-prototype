package com.upgradeguard.dependency.discovery;

import org.apache.maven.model.building.DefaultModelBuilderFactory;
import org.apache.maven.model.building.DefaultModelBuildingRequest;
import org.apache.maven.model.building.ModelBuildingResult;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MavenProfileActivationParityExtendedTest {

    @TempDir
    Path tempDirectory;

    @Test
    void shouldMatchMavenForDerivedOsFamilyFromOsName() throws Exception {
        String pom = """
            <project xmlns="http://maven.apache.org/POM/4.0.0">
                <modelVersion>4.0.0</modelVersion>
                <groupId>com.example</groupId>
                <artifactId>derived-os-family-test</artifactId>
                <version>1.0.0</version>
                <profiles>
                    <profile>
                        <id>unix-profile</id>
                        <activation><os><family>unix</family></os></activation>
                        <dependencies><dependency>
                            <groupId>com.example</groupId><artifactId>unix-marker</artifactId><version>1.0.0</version>
                        </dependency></dependencies>
                    </profile>
                    <profile>
                        <id>mac-profile</id>
                        <activation><os><family>mac</family></os></activation>
                        <dependencies><dependency>
                            <groupId>com.example</groupId><artifactId>mac-marker</artifactId><version>1.0.0</version>
                        </dependency></dependencies>
                    </profile>
                </profiles>
            </project>
            """;

        Path pomFile = tempDirectory.resolve("derived-os-family-pom.xml");
        Files.writeString(pomFile, pom);

        List<MavenProfileDefinition> profiles =
                new MavenProfileDiscovery().discover(pom, "derived-os-family-pom.xml");

        // Host OS parity against Maven DefaultModelBuilder directly.
        String hostOsName = System.getProperty("os.name");
        Properties hostProperties = new Properties();
        hostProperties.setProperty("os.name", hostOsName);
        hostProperties.setProperty("os.arch", System.getProperty("os.arch"));
        hostProperties.setProperty("os.version", System.getProperty("os.version"));

        DefaultModelBuildingRequest hostRequest = new DefaultModelBuildingRequest();
        hostRequest.setPomFile(pomFile.toFile());
        hostRequest.setSystemProperties(hostProperties);
        hostRequest.setValidationLevel(DefaultModelBuildingRequest.VALIDATION_LEVEL_MINIMAL);

        ModelBuildingResult hostResult =
                new DefaultModelBuilderFactory().newInstance().build(hostRequest);

        MavenBuildContext hostContext = new MavenBuildContext(
                "21.0.8", hostOsName, null,
                System.getProperty("os.arch"), System.getProperty("os.version"),
                Map.of("os.name", hostOsName), tempDirectory, Set.of(), Set.of()
        );
        Set<MavenProfileDefinition> hostActive =
                new MavenProfileActivationEvaluator().evaluate(profiles, hostContext);
        for (String[] pair : List.of(
                new String[]{"unix-profile", "unix-marker"},
                new String[]{"mac-profile", "mac-marker"}
        )) {
            boolean mavenActivated = hostResult.getEffectiveModel().getDependencies().stream()
                    .anyMatch(d -> d.getArtifactId().equals(pair[1]));
            boolean evaluatorActivated = hostActive.stream()
                    .anyMatch(p -> p.profileId().equals(pair[0]));
            assertEquals(mavenActivated, evaluatorActivated,
                    "Host OS family mismatch for " + hostOsName + " / " + pair[0]);
        }

        // Cross-OS family evaluation is host-independent (does not leak host File.pathSeparator).
        for (Object[] expectedCase : List.of(
                new Object[]{"Mac OS X", true, true},
                new Object[]{"Linux", true, false},
                new Object[]{"Windows 11", false, false}
        )) {
            String osName = (String) expectedCase[0];
            boolean expectUnix = (boolean) expectedCase[1];
            boolean expectMac = (boolean) expectedCase[2];

            MavenBuildContext context = new MavenBuildContext(
                    "21.0.8", osName, null, "aarch64", "14.5",
                    Map.of("os.name", osName, "os.arch", "aarch64", "os.version", "14.5"),
                    tempDirectory, Set.of(), Set.of()
            );

            Set<MavenProfileDefinition> active =
                    new MavenProfileActivationEvaluator().evaluate(profiles, context);

            assertEquals(expectUnix,
                    active.stream().anyMatch(p -> p.profileId().equals("unix-profile")),
                    "Cross-OS unix family mismatch for " + osName);
            assertEquals(expectMac,
                    active.stream().anyMatch(p -> p.profileId().equals("mac-profile")),
                    "Cross-OS mac family mismatch for " + osName);
        }
    }

    @Test
    void shouldMatchMavenForOsArchAndVersionRegexAndNegation() throws Exception {
        String pom = """
            <project xmlns="http://maven.apache.org/POM/4.0.0">
                <modelVersion>4.0.0</modelVersion>
                <groupId>com.example</groupId>
                <artifactId>os-arch-version-test</artifactId>
                <version>1.0.0</version>
                <profiles>
                    <profile>
                        <id>arch-amd64</id>
                        <activation><os><arch>AMD64</arch></os></activation>
                        <dependencies><dependency>
                            <groupId>com.example</groupId><artifactId>arch-marker</artifactId><version>1.0.0</version>
                        </dependency></dependencies>
                    </profile>
                    <profile>
                        <id>version-regex</id>
                        <activation><os><version>regex:6\\.8\\..*</version></os></activation>
                        <dependencies><dependency>
                            <groupId>com.example</groupId><artifactId>version-regex-marker</artifactId><version>1.0.0</version>
                        </dependency></dependencies>
                    </profile>
                    <profile>
                        <id>version-not-10</id>
                        <activation><os><version>!10.0</version></os></activation>
                        <dependencies><dependency>
                            <groupId>com.example</groupId><artifactId>version-not-10-marker</artifactId><version>1.0.0</version>
                        </dependency></dependencies>
                    </profile>
                </profiles>
            </project>
            """;

        Path pomFile = tempDirectory.resolve("os-arch-version-pom.xml");
        Files.writeString(pomFile, pom);
        List<MavenProfileDefinition> profiles =
                new MavenProfileDiscovery().discover(pom, "os-arch-version-pom.xml");

        for (String[] env : List.of(
                new String[]{"Linux", "amd64", "6.8.0-45-generic"},
                new String[]{"Windows 11", "amd64", "10.0"},
                new String[]{"Mac OS X", "aarch64", "14.5"}
        )) {
            Properties props = new Properties();
            props.setProperty("os.name", env[0]);
            props.setProperty("os.arch", env[1]);
            props.setProperty("os.version", env[2]);

            DefaultModelBuildingRequest request = new DefaultModelBuildingRequest();
            request.setPomFile(pomFile.toFile());
            request.setSystemProperties(props);
            request.setValidationLevel(DefaultModelBuildingRequest.VALIDATION_LEVEL_MINIMAL);

            ModelBuildingResult result =
                    new DefaultModelBuilderFactory().newInstance().build(request);

            MavenBuildContext context = new MavenBuildContext(
                    "21.0.8", env[0], null, env[1], env[2],
                    Map.of("os.name", env[0], "os.arch", env[1], "os.version", env[2]),
                    tempDirectory, Set.of(), Set.of()
            );

            Set<MavenProfileDefinition> active =
                    new MavenProfileActivationEvaluator().evaluate(profiles, context);

            for (String[] pair : List.of(
                    new String[]{"arch-amd64", "arch-marker"},
                    new String[]{"version-regex", "version-regex-marker"},
                    new String[]{"version-not-10", "version-not-10-marker"}
            )) {
                boolean mavenActivated = result.getEffectiveModel().getDependencies().stream()
                        .anyMatch(d -> d.getArtifactId().equals(pair[1]));
                boolean evaluatorActivated = active.stream()
                        .anyMatch(p -> p.profileId().equals(pair[0]));
                assertEquals(mavenActivated, evaluatorActivated,
                        "Mismatch for " + env[0] + "/" + env[1] + "/" + env[2] + " profile " + pair[0]);
            }
        }
    }

    @Test
    void shouldMatchMavenForPropertyEmptyValueAndNegatedNameWithValue() throws Exception {
        String pom = """
            <project xmlns="http://maven.apache.org/POM/4.0.0">
                <modelVersion>4.0.0</modelVersion>
                <groupId>com.example</groupId>
                <artifactId>property-parity-test</artifactId>
                <version>1.0.0</version>
                <profiles>
                    <profile>
                        <id>prop-present</id>
                        <activation><property><name>flag</name></property></activation>
                        <dependencies><dependency>
                            <groupId>com.example</groupId><artifactId>prop-present-marker</artifactId><version>1.0.0</version>
                        </dependency></dependencies>
                    </profile>
                    <profile>
                        <id>prop-missing</id>
                        <activation><property><name>!flag</name></property></activation>
                        <dependencies><dependency>
                            <groupId>com.example</groupId><artifactId>prop-missing-marker</artifactId><version>1.0.0</version>
                        </dependency></dependencies>
                    </profile>
                    <profile>
                        <id>prop-negated-name-with-value</id>
                        <activation><property><name>!mode</name><value>prod</value></property></activation>
                        <dependencies><dependency>
                            <groupId>com.example</groupId><artifactId>prop-neg-name-val-marker</artifactId><version>1.0.0</version>
                        </dependency></dependencies>
                    </profile>
                    <profile>
                        <id>prop-negated-value</id>
                        <activation><property><name>env</name><value>!local</value></property></activation>
                        <dependencies><dependency>
                            <groupId>com.example</groupId><artifactId>prop-neg-val-marker</artifactId><version>1.0.0</version>
                        </dependency></dependencies>
                    </profile>
                </profiles>
            </project>
            """;

        Path pomFile = tempDirectory.resolve("property-parity-pom.xml");
        Files.writeString(pomFile, pom);
        List<MavenProfileDefinition> profiles =
                new MavenProfileDiscovery().discover(pom, "property-parity-pom.xml");

        List<Map<String, String>> cases = List.of(
                Map.of("flag", ""),
                Map.of("flag", "on"),
                Map.of("mode", "prod"),
                Map.of("mode", "dev"),
                Map.of("env", "local"),
                Map.of("env", "staging"),
                Map.of()
        );

        for (Map<String, String> caseProps : cases) {
            Properties props = new Properties();
            props.putAll(caseProps);

            DefaultModelBuildingRequest request = new DefaultModelBuildingRequest();
            request.setPomFile(pomFile.toFile());
            request.setSystemProperties(props);
            request.setValidationLevel(DefaultModelBuildingRequest.VALIDATION_LEVEL_MINIMAL);

            ModelBuildingResult result =
                    new DefaultModelBuilderFactory().newInstance().build(request);

            MavenBuildContext context = new MavenBuildContext(
                    "21.0.8", null, null, null, null,
                    caseProps, tempDirectory, Set.of(), Set.of()
            );

            Set<MavenProfileDefinition> active =
                    new MavenProfileActivationEvaluator().evaluate(profiles, context);

            for (String[] pair : List.of(
                    new String[]{"prop-present", "prop-present-marker"},
                    new String[]{"prop-missing", "prop-missing-marker"},
                    new String[]{"prop-negated-name-with-value", "prop-neg-name-val-marker"},
                    new String[]{"prop-negated-value", "prop-neg-val-marker"}
            )) {
                boolean mavenActivated = result.getEffectiveModel().getDependencies().stream()
                        .anyMatch(d -> d.getArtifactId().equals(pair[1]));
                boolean evaluatorActivated = active.stream()
                        .anyMatch(p -> p.profileId().equals(pair[0]));
                assertEquals(mavenActivated, evaluatorActivated,
                        "Property mismatch for " + caseProps + " profile " + pair[0]);
            }
        }
    }

    @Test
    void shouldMatchMavenForFileExistsPrecedenceAndModuleRelativePath() throws Exception {
        Path moduleDir = tempDirectory.resolve("module-a");
        Files.createDirectories(moduleDir);
        Files.createFile(moduleDir.resolve("present.flag"));

        String pom = """
            <project xmlns="http://maven.apache.org/POM/4.0.0">
                <modelVersion>4.0.0</modelVersion>
                <groupId>com.example</groupId>
                <artifactId>module-a</artifactId>
                <version>1.0.0</version>
                <profiles>
                    <profile>
                        <id>both-file-conditions</id>
                        <activation>
                            <file>
                                <exists>present.flag</exists>
                                <missing>present.flag</missing>
                            </file>
                        </activation>
                        <dependencies><dependency>
                            <groupId>com.example</groupId><artifactId>both-file-marker</artifactId><version>1.0.0</version>
                        </dependency></dependencies>
                    </profile>
                    <profile>
                        <id>missing-only</id>
                        <activation>
                            <file>
                                <missing>${project.basedir}/absent.flag</missing>
                            </file>
                        </activation>
                        <dependencies><dependency>
                            <groupId>com.example</groupId><artifactId>missing-only-marker</artifactId><version>1.0.0</version>
                        </dependency></dependencies>
                    </profile>
                </profiles>
            </project>
            """;

        Path pomFile = moduleDir.resolve("pom.xml");
        Files.writeString(pomFile, pom);

        DefaultModelBuildingRequest request = new DefaultModelBuildingRequest();
        request.setPomFile(pomFile.toFile());
        request.setSystemProperties(new Properties());
        request.setValidationLevel(DefaultModelBuildingRequest.VALIDATION_LEVEL_MINIMAL);

        ModelBuildingResult result =
                new DefaultModelBuilderFactory().newInstance().build(request);

        List<MavenProfileDefinition> profiles =
                new MavenProfileDiscovery().discover(pom, "module-a/pom.xml");

        MavenBuildContext context = new MavenBuildContext(
                "21.0.8", null, null, null, null,
                Map.of(), tempDirectory, Set.of(), Set.of()
        );

        Set<MavenProfileDefinition> active =
                new MavenProfileActivationEvaluator().evaluate(profiles, context);

        for (String[] pair : List.of(
                new String[]{"both-file-conditions", "both-file-marker"},
                new String[]{"missing-only", "missing-only-marker"}
        )) {
            boolean mavenActivated = result.getEffectiveModel().getDependencies().stream()
                    .anyMatch(d -> d.getArtifactId().equals(pair[1]));
            boolean evaluatorActivated = active.stream()
                    .anyMatch(p -> p.profileId().equals(pair[0]));
            assertEquals(mavenActivated, evaluatorActivated,
                    "File activation mismatch for profile " + pair[0]);
        }
    }

    @Test
    void shouldMatchMavenForExplicitDeactivationPrecedenceAndActiveByDefaultSuppression() throws Exception {
        String pom = """
            <project xmlns="http://maven.apache.org/POM/4.0.0">
                <modelVersion>4.0.0</modelVersion>
                <groupId>com.example</groupId>
                <artifactId>interaction-test</artifactId>
                <version>1.0.0</version>
                <profiles>
                    <profile>
                        <id>default-p</id>
                        <activation><activeByDefault>true</activeByDefault></activation>
                        <dependencies><dependency>
                            <groupId>com.example</groupId><artifactId>default-marker</artifactId><version>1.0.0</version>
                        </dependency></dependencies>
                    </profile>
                    <profile>
                        <id>conflict-p</id>
                        <dependencies><dependency>
                            <groupId>com.example</groupId><artifactId>conflict-marker</artifactId><version>1.0.0</version>
                        </dependency></dependencies>
                    </profile>
                </profiles>
            </project>
            """;

        Path pomFile = tempDirectory.resolve("interaction-pom.xml");
        Files.writeString(pomFile, pom);

        DefaultModelBuildingRequest request = new DefaultModelBuildingRequest();
        request.setPomFile(pomFile.toFile());
        request.setSystemProperties(new Properties());
        request.setActiveProfileIds(List.of("conflict-p"));
        request.setInactiveProfileIds(List.of("conflict-p"));
        request.setValidationLevel(DefaultModelBuildingRequest.VALIDATION_LEVEL_MINIMAL);

        ModelBuildingResult result =
                new DefaultModelBuilderFactory().newInstance().build(request);

        List<MavenProfileDefinition> profiles =
                new MavenProfileDiscovery().discover(pom, "interaction-pom.xml");

        MavenBuildContext context = new MavenBuildContext(
                "21.0.8", null, null, null, null,
                Map.of(), tempDirectory, Set.of("conflict-p"), Set.of("conflict-p")
        );

        Set<MavenProfileDefinition> active =
                new MavenProfileActivationEvaluator().evaluate(profiles, context);

        for (String[] pair : List.of(
                new String[]{"default-p", "default-marker"},
                new String[]{"conflict-p", "conflict-marker"}
        )) {
            boolean mavenActivated = result.getEffectiveModel().getDependencies().stream()
                    .anyMatch(d -> d.getArtifactId().equals(pair[1]));
            boolean evaluatorActivated = active.stream()
                    .anyMatch(p -> p.profileId().equals(pair[0]));
            assertEquals(mavenActivated, evaluatorActivated,
                    "Interaction mismatch for profile " + pair[0]);
        }
    }

    @Test
    void shouldMatchMavenForParentAndChildActiveByDefaultEvaluation() throws Exception {
        String parentPom = """
            <project xmlns="http://maven.apache.org/POM/4.0.0">
                <modelVersion>4.0.0</modelVersion>
                <groupId>com.example</groupId>
                <artifactId>parent-app</artifactId>
                <version>1.0.0</version>
                <packaging>pom</packaging>
                <profiles>
                    <profile>
                        <id>parent-default</id>
                        <activation><activeByDefault>true</activeByDefault></activation>
                        <dependencies><dependency>
                            <groupId>com.example</groupId><artifactId>parent-default-marker</artifactId><version>1.0.0</version>
                        </dependency></dependencies>
                    </profile>
                </profiles>
            </project>
            """;

        String childPom = """
            <project xmlns="http://maven.apache.org/POM/4.0.0">
                <modelVersion>4.0.0</modelVersion>
                <parent>
                    <groupId>com.example</groupId>
                    <artifactId>parent-app</artifactId>
                    <version>1.0.0</version>
                    <relativePath>../pom.xml</relativePath>
                </parent>
                <artifactId>child-app</artifactId>
                <profiles>
                    <profile>
                        <id>child-explicit</id>
                        <dependencies><dependency>
                            <groupId>com.example</groupId><artifactId>child-explicit-marker</artifactId><version>1.0.0</version>
                        </dependency></dependencies>
                    </profile>
                </profiles>
            </project>
            """;

        Path childDir = tempDirectory.resolve("child");
        Files.createDirectories(childDir);
        Files.writeString(tempDirectory.resolve("pom.xml"), parentPom);
        Path childPomFile = childDir.resolve("pom.xml");
        Files.writeString(childPomFile, childPom);

        DefaultModelBuildingRequest request = new DefaultModelBuildingRequest();
        request.setPomFile(childPomFile.toFile());
        request.setSystemProperties(new Properties());
        request.setActiveProfileIds(List.of("child-explicit"));
        request.setValidationLevel(DefaultModelBuildingRequest.VALIDATION_LEVEL_MINIMAL);

        ModelBuildingResult result =
                new DefaultModelBuilderFactory().newInstance().build(request);

        List<MavenProfileDefinition> allProfiles = new MavenProfileDiscovery().discover(List.of(
                new BuildFileContent("pom.xml", "pom.xml", BuildTool.MAVEN, DependencyFileRole.ROOT_BUILD, parentPom),
                new BuildFileContent("pom.xml", "child/pom.xml", BuildTool.MAVEN, DependencyFileRole.MODULE_BUILD, childPom)
        ));

        MavenBuildContext context = new MavenBuildContext(
                "21.0.8", null, null, null, null,
                Map.of(), tempDirectory, Set.of("child-explicit"), Set.of()
        );

        Set<MavenProfileDefinition> active =
                new MavenProfileActivationEvaluator().evaluate(allProfiles, context);

        // Parent's activeByDefault profile stays active; its effective dependency inherits into child.
        boolean mavenParentDefault = result.getEffectiveModel().getDependencies().stream()
                .anyMatch(d -> d.getArtifactId().equals("parent-default-marker"));
        boolean evaluatorParentDefault = active.stream()
                .anyMatch(p -> p.profileId().equals("parent-default"));
        assertTrue(mavenParentDefault);
        assertEquals(mavenParentDefault, evaluatorParentDefault);

        boolean mavenChildExplicit = result.getEffectiveModel().getDependencies().stream()
                .anyMatch(d -> d.getArtifactId().equals("child-explicit-marker"));
        boolean evaluatorChildExplicit = active.stream()
                .anyMatch(p -> p.profileId().equals("child-explicit"));
        assertTrue(mavenChildExplicit);
        assertEquals(mavenChildExplicit, evaluatorChildExplicit);
    }

    @Test
    void shouldMatchMavenForJdkExactVersionAndNegatedRangeBehavior() throws Exception {
        String pom = """
            <project xmlns="http://maven.apache.org/POM/4.0.0">
                <modelVersion>4.0.0</modelVersion>
                <groupId>com.example</groupId>
                <artifactId>jdk-edge-test</artifactId>
                <version>1.0.0</version>
                <profiles>
                    <profile>
                        <id>exact-jdk</id>
                        <activation><jdk>[21.0.8]</jdk></activation>
                        <dependencies><dependency>
                            <groupId>com.example</groupId><artifactId>exact-jdk-marker</artifactId><version>1.0.0</version>
                        </dependency></dependencies>
                    </profile>
                    <profile>
                        <id>exact-jdk-range</id>
                        <activation><jdk>[21.0.8,21.0.8]</jdk></activation>
                        <dependencies><dependency>
                            <groupId>com.example</groupId><artifactId>exact-jdk-range-marker</artifactId><version>1.0.0</version>
                        </dependency></dependencies>
                    </profile>
                    <profile>
                        <id>open-upper-jdk</id>
                        <activation><jdk>[17,)</jdk></activation>
                        <dependencies><dependency>
                            <groupId>com.example</groupId><artifactId>open-upper-marker</artifactId><version>1.0.0</version>
                        </dependency></dependencies>
                    </profile>
                    <profile>
                        <id>open-lower-jdk</id>
                        <activation><jdk>(,21)</jdk></activation>
                        <dependencies><dependency>
                            <groupId>com.example</groupId><artifactId>open-lower-marker</artifactId><version>1.0.0</version>
                        </dependency></dependencies>
                    </profile>
                </profiles>
            </project>
            """;

        Path pomFile = tempDirectory.resolve("jdk-edge-pom.xml");
        Files.writeString(pomFile, pom);
        List<MavenProfileDefinition> profiles =
                new MavenProfileDiscovery().discover(pom, "jdk-edge-pom.xml");

        for (String jdk : List.of("11.0.24", "17.0.12", "21.0.8", "22.0.0")) {
            Properties props = new Properties();
            props.setProperty("java.version", jdk);

            DefaultModelBuildingRequest request = new DefaultModelBuildingRequest();
            request.setPomFile(pomFile.toFile());
            request.setSystemProperties(props);
            request.setValidationLevel(DefaultModelBuildingRequest.VALIDATION_LEVEL_MINIMAL);

            ModelBuildingResult result =
                    new DefaultModelBuilderFactory().newInstance().build(request);

            MavenBuildContext context = new MavenBuildContext(
                    jdk, null, null, null, null,
                    Map.of("java.version", jdk), tempDirectory, Set.of(), Set.of()
            );

            Set<MavenProfileDefinition> active =
                    new MavenProfileActivationEvaluator().evaluate(profiles, context);

            // Valid JDK range expressions match Maven 3.9.11 across all tested versions.
            for (String[] pair : List.of(
                    new String[]{"exact-jdk-range", "exact-jdk-range-marker"},
                    new String[]{"open-upper-jdk", "open-upper-marker"},
                    new String[]{"open-lower-jdk", "open-lower-marker"}
            )) {
                boolean mavenActivated = result.getEffectiveModel().getDependencies().stream()
                        .anyMatch(d -> d.getArtifactId().equals(pair[1]));
                boolean evaluatorActivated = active.stream()
                        .anyMatch(p -> p.profileId().equals(pair[0]));
                assertEquals(mavenActivated, evaluatorActivated,
                        "JDK edge mismatch for " + jdk + " profile " + pair[0]);
            }

            // Single-element [21.0.8] triggers a parsing bug in Maven 3.9.11
            // (false for 21.0.8 due to NumberFormatException on "8]", true for 22.0.0
            // because comparison short-circuits on the major version token). Our
            // evaluator intentionally rejects it consistently as false.
            assertFalse(active.stream().anyMatch(p -> p.profileId().equals("exact-jdk")),
                    "Single-element JDK range [21.0.8] should return false consistently");
        }
    }

    @Test
    void shouldMatchMavenWhenOsVersionUsesNegatedRegexLiteral() throws Exception {
        String pom = """
            <project xmlns="http://maven.apache.org/POM/4.0.0">
                <modelVersion>4.0.0</modelVersion>
                <groupId>com.example</groupId>
                <artifactId>os-version-neg-regex-test</artifactId>
                <version>1.0.0</version>
                <profiles>
                    <profile>
                        <id>neg-regex-version</id>
                        <activation><os><version>!regex:10\\..*</version></os></activation>
                        <dependencies><dependency>
                            <groupId>com.example</groupId><artifactId>neg-regex-marker</artifactId><version>1.0.0</version>
                        </dependency></dependencies>
                    </profile>
                </profiles>
            </project>
            """;

        Path pomFile = tempDirectory.resolve("os-version-neg-regex.xml");
        Files.writeString(pomFile, pom);
        List<MavenProfileDefinition> profiles =
                new MavenProfileDiscovery().discover(pom, "os-version-neg-regex.xml");

        Properties props = new Properties();
        props.setProperty("os.name", "Windows 11");
        props.setProperty("os.arch", "amd64");
        props.setProperty("os.version", "10.0");

        DefaultModelBuildingRequest request = new DefaultModelBuildingRequest();
        request.setPomFile(pomFile.toFile());
        request.setSystemProperties(props);
        request.setValidationLevel(DefaultModelBuildingRequest.VALIDATION_LEVEL_MINIMAL);

        ModelBuildingResult result =
                new DefaultModelBuilderFactory().newInstance().build(request);

        MavenBuildContext context = new MavenBuildContext(
                "21.0.8", "Windows 11", null, "amd64", "10.0",
                Map.of("os.name", "Windows 11", "os.arch", "amd64", "os.version", "10.0"),
                tempDirectory, Set.of(), Set.of()
        );

        boolean mavenActivated = result.getEffectiveModel().getDependencies().stream()
                .anyMatch(d -> d.getArtifactId().equals("neg-regex-marker"));
        boolean evaluatorActivated = new MavenProfileActivationEvaluator()
                .evaluate(profiles, context).stream()
                .anyMatch(p -> p.profileId().equals("neg-regex-version"));

        // Maven 3.9.11 treats "!regex:..." as a negated literal string, not a negated regex.
        assertTrue(mavenActivated);
        assertEquals(mavenActivated, evaluatorActivated);
        assertFalse(context.activeProfiles().contains("neg-regex-version"));
    }
}
