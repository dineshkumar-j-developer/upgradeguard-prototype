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
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

class MavenEffectiveModelBuilderContextTest {

    @TempDir
    Path tempDirectory;

    private final MavenProfileDiscovery profileDiscovery = new MavenProfileDiscovery();
    private final MavenProfileActivationEvaluator activationEvaluator = new MavenProfileActivationEvaluator();
    private final MavenBuildContextGenerator contextGenerator =
            new MavenBuildContextGenerator(activationEvaluator);
    private final MavenEffectiveModelBuilder modelBuilder =
            new MavenEffectiveModelBuilder(profileDiscovery, activationEvaluator);

    private BuildFileContent pomFile(String path, String xml) {
        return new BuildFileContent(
                "pom.xml",
                path,
                BuildTool.MAVEN,
                "pom.xml".equals(path) ? DependencyFileRole.ROOT_BUILD : DependencyFileRole.MODULE_BUILD,
                xml
        );
    }

    private Set<String> artifactIds(ContextEffectiveModelResult result, String sourceFile) {
        return result.dependencies().stream()
                .filter(d -> sourceFile.equals(d.sourceFile()))
                .map(DependencyDeclaration::artifactId)
                .collect(Collectors.toSet());
    }

    private DependencyDeclaration findDependency(
            ContextEffectiveModelResult result,
            String sourceFile,
            String artifactId
    ) {
        return result.dependencies().stream()
                .filter(d -> sourceFile.equals(d.sourceFile()) && artifactId.equals(d.artifactId()))
                .findFirst()
                .orElseThrow(() -> new AssertionError(
                        "Missing dependency " + artifactId + " in " + sourceFile + " for context " + result.contextId()
                ));
    }

    @Test
    void shouldRejectNullContextWithoutFallingBackToHostEnvironment() {
        List<BuildFileContent> files = List.of(pomFile("pom.xml", """
                <project xmlns="http://maven.apache.org/POM/4.0.0">
                    <modelVersion>4.0.0</modelVersion>
                    <groupId>com.example</groupId>
                    <artifactId>null-ctx-test</artifactId>
                    <version>1.0.0</version>
                </project>
                """));

        assertThrows(IllegalArgumentException.class,
                () -> modelBuilder.buildForContext(files, null));
    }

    @Test
    void shouldProduceDifferentEffectiveModelsForDifferentProfilesAndOsAndJdk() throws Exception {
        String pom = """
                <project xmlns="http://maven.apache.org/POM/4.0.0">
                    <modelVersion>4.0.0</modelVersion>
                    <groupId>com.example</groupId>
                    <artifactId>context-diff-app</artifactId>
                    <version>1.0.0</version>

                    <dependencies>
                        <dependency>
                            <groupId>com.example</groupId>
                            <artifactId>core-lib</artifactId>
                            <version>1.0.0</version>
                        </dependency>
                    </dependencies>

                    <profiles>
                        <profile>
                            <id>linux-only</id>
                            <activation><os><family>unix</family></os></activation>
                            <dependencies>
                                <dependency>
                                    <groupId>com.example</groupId>
                                    <artifactId>epoll-transport</artifactId>
                                    <version>2.0.0</version>
                                </dependency>
                            </dependencies>
                        </profile>
                        <profile>
                            <id>windows-only</id>
                            <activation><os><family>windows</family></os></activation>
                            <dependencies>
                                <dependency>
                                    <groupId>com.example</groupId>
                                    <artifactId>windows-native</artifactId>
                                    <version>2.0.0</version>
                                </dependency>
                            </dependencies>
                        </profile>
                        <profile>
                            <id>jdk-17-compat</id>
                            <activation><jdk>17</jdk></activation>
                            <dependencies>
                                <dependency>
                                    <groupId>com.example</groupId>
                                    <artifactId>jdk17-shim</artifactId>
                                    <version>1.5.0</version>
                                </dependency>
                            </dependencies>
                        </profile>
                        <profile>
                            <id>jdk-21-modern</id>
                            <activation><jdk>21</jdk></activation>
                            <dependencies>
                                <dependency>
                                    <groupId>com.example</groupId>
                                    <artifactId>jdk21-ext</artifactId>
                                    <version>3.0.0</version>
                                </dependency>
                            </dependencies>
                        </profile>
                        <profile>
                            <id>production</id>
                            <dependencies>
                                <dependency>
                                    <groupId>com.example</groupId>
                                    <artifactId>metrics-exporter</artifactId>
                                    <version>4.1.0</version>
                                </dependency>
                            </dependencies>
                        </profile>
                        <profile>
                            <id>development</id>
                            <activation><activeByDefault>true</activeByDefault></activation>
                            <dependencies>
                                <dependency>
                                    <groupId>com.example</groupId>
                                    <artifactId>devtools-helper</artifactId>
                                    <version>0.9.0</version>
                                </dependency>
                            </dependencies>
                        </profile>
                    </profiles>
                </project>
                """;

        List<BuildFileContent> files = List.of(pomFile("pom.xml", pom));
        List<MavenProfileDefinition> discovered = profileDiscovery.discover(files);

        BuildContextGenerationResult gen = contextGenerator.generate(
                discovered,
                new BuildContextGenerationRequest(
                        List.of(
                                new SupportedEnvironment(
                                        "linux-jdk21-prod", "21.0.8", "Linux", null, "amd64", "6.8.0",
                                        Map.of(), Map.of(), Set.of("production"), Set.of(), "TEST"
                                ),
                                new SupportedEnvironment(
                                        "win-jdk17-dev", "17.0.12", "Windows 11", null, "amd64", "10.0",
                                        Map.of(), Map.of(), Set.of(), Set.of("windows-only"), "TEST"
                                )
                        ),
                        Set.of(), Set.of(), null
                )
        );

        List<ContextEffectiveModelResult> results = modelBuilder.buildForContexts(files, gen.contexts());
        assertEquals(2, results.size());

        ContextEffectiveModelResult linuxProd = results.get(0);
        assertEquals(EffectiveModelStatus.SUCCESS, linuxProd.status());
        assertNull(linuxProd.failureReason());
        assertEquals(Set.of("core-lib", "epoll-transport", "jdk21-ext", "metrics-exporter"),
                artifactIds(linuxProd, "pom.xml"));
        assertEquals("DIRECT", findDependency(linuxProd, "pom.xml", "core-lib").declarationType());
        assertEquals("PROFILE", findDependency(linuxProd, "pom.xml", "epoll-transport").declarationType());
        assertEquals("PROFILE", findDependency(linuxProd, "pom.xml", "metrics-exporter").declarationType());
        assertEquals(Set.of("jdk-21-modern", "linux-only", "production"), linuxProd.activeProfileIds());

        ContextEffectiveModelResult winDev = results.get(1);
        assertEquals(EffectiveModelStatus.SUCCESS, winDev.status());
        // windows-only was explicitly deactivated; jdk-17-compat matched automatically.
        assertEquals(Set.of("core-lib", "jdk17-shim"), artifactIds(winDev, "pom.xml"));
        assertEquals(Set.of("jdk-17-compat"), winDev.activeProfileIds());
    }

    @Test
    void shouldHandleExplicitActivationDeactivationAndActiveByDefaultSuppression() throws Exception {
        String pom = """
                <project xmlns="http://maven.apache.org/POM/4.0.0">
                    <modelVersion>4.0.0</modelVersion>
                    <groupId>com.example</groupId>
                    <artifactId>profile-control-app</artifactId>
                    <version>1.0.0</version>

                    <profiles>
                        <profile>
                            <id>default-p</id>
                            <activation><activeByDefault>true</activeByDefault></activation>
                            <dependencies>
                                <dependency>
                                    <groupId>com.example</groupId>
                                    <artifactId>default-dep</artifactId>
                                    <version>1.0.0</version>
                                </dependency>
                            </dependencies>
                        </profile>
                        <profile>
                            <id>explicit-p</id>
                            <dependencies>
                                <dependency>
                                    <groupId>com.example</groupId>
                                    <artifactId>explicit-dep</artifactId>
                                    <version>1.0.0</version>
                                </dependency>
                            </dependencies>
                        </profile>
                    </profiles>
                </project>
                """;

        List<BuildFileContent> files = List.of(pomFile("pom.xml", pom));

        MavenBuildContext defaultOnly = new MavenBuildContext(
                "ctx-default", "21.0.8", "Linux", null, "amd64", "6.8.0",
                Map.of(), Map.of(), null, Set.of(), Set.of(), Set.of(), Set.of(), "TEST"
        );
        MavenBuildContext explicitActive = new MavenBuildContext(
                "ctx-explicit", "21.0.8", "Linux", null, "amd64", "6.8.0",
                Map.of(), Map.of(), null, Set.of("explicit-p"), Set.of(), Set.of(), Set.of(), "TEST"
        );
        MavenBuildContext deactivatedOverridesActive = new MavenBuildContext(
                "ctx-deactivated", "21.0.8", "Linux", null, "amd64", "6.8.0",
                Map.of(), Map.of(), null, Set.of("explicit-p"), Set.of("explicit-p"), Set.of(), Set.of(), "TEST"
        );

        List<ContextEffectiveModelResult> results = modelBuilder.buildForContexts(
                files, List.of(defaultOnly, explicitActive, deactivatedOverridesActive)
        );

        assertEquals(Set.of("default-dep"), artifactIds(results.get(0), "pom.xml"));
        assertEquals(Set.of("explicit-dep"), artifactIds(results.get(1), "pom.xml"));
        // Deactivation wins over explicit activation, so default-p stays active.
        assertEquals(Set.of("default-dep"), artifactIds(results.get(2), "pom.xml"));
    }

    @Test
    void shouldSeparateUserPropertiesFromSystemPropertiesWithMavenPrecedence() throws Exception {
        String pom = """
                <project xmlns="http://maven.apache.org/POM/4.0.0">
                    <modelVersion>4.0.0</modelVersion>
                    <groupId>com.example</groupId>
                    <artifactId>props-precedence-app</artifactId>
                    <version>1.0.0</version>

                    <properties>
                        <app.version>1.0.0</app.version>
                        <target.env>${env}</target.env>
                    </properties>

                    <dependencies>
                        <dependency>
                            <groupId>com.example</groupId>
                            <artifactId>env-aware-lib</artifactId>
                            <version>${lib.version}</version>
                        </dependency>
                    </dependencies>

                    <profiles>
                        <profile>
                            <id>prod-profile</id>
                            <activation>
                                <property><name>env</name><value>production</value></property>
                            </activation>
                            <properties>
                                <lib.version>2.0.0-prod</lib.version>
                            </properties>
                        </profile>
                        <profile>
                            <id>dev-profile</id>
                            <activation>
                                <property><name>env</name><value>development</value></property>
                            </activation>
                            <properties>
                                <lib.version>2.0.0-dev</lib.version>
                            </properties>
                        </profile>
                        <profile>
                            <id>feature-present</id>
                            <activation>
                                <property><name>feature.flag</name></property>
                            </activation>
                            <dependencies>
                                <dependency>
                                    <groupId>com.example</groupId>
                                    <artifactId>feature-module</artifactId>
                                    <version>1.0.0</version>
                                </dependency>
                            </dependencies>
                        </profile>
                    </profiles>
                </project>
                """;

        List<BuildFileContent> files = List.of(pomFile("pom.xml", pom));

        // User property env=production MUST override system property env=development.
        // Empty user property feature.flag="" MUST shadow system property feature.flag=enabled.
        MavenBuildContext ctxUserOverrides = new MavenBuildContext(
                "ctx-user-overrides",
                "21.0.8", "Linux", null, "amd64", "6.8.0",
                Map.of("env", "development", "feature.flag", "enabled"),
                Map.of("env", "production", "feature.flag", ""),
                null, Set.of(), Set.of(), Set.of(), Set.of(), "TEST"
        );

        MavenBuildContext ctxSystemOnly = new MavenBuildContext(
                "ctx-system-only",
                "21.0.8", "Linux", null, "amd64", "6.8.0",
                Map.of("env", "development", "feature.flag", "enabled"),
                Map.of(),
                null, Set.of(), Set.of(), Set.of(), Set.of(), "TEST"
        );

        ContextEffectiveModelResult userOverrides = modelBuilder.buildForContext(files, ctxUserOverrides);
        ContextEffectiveModelResult systemOnly = modelBuilder.buildForContext(files, ctxSystemOnly);

        assertEquals(EffectiveModelStatus.SUCCESS, userOverrides.status());
        assertEquals("2.0.0-prod", findDependency(userOverrides, "pom.xml", "env-aware-lib").version());
        assertEquals("production", userOverrides.effectivePropertiesByPom().get("pom.xml").get("target.env"));
        assertFalse(artifactIds(userOverrides, "pom.xml").contains("feature-module"));
        assertEquals(Set.of("prod-profile"), userOverrides.activeProfileIds());

        assertEquals(EffectiveModelStatus.SUCCESS, systemOnly.status());
        assertEquals("2.0.0-dev", findDependency(systemOnly, "pom.xml", "env-aware-lib").version());
        assertEquals("development", systemOnly.effectivePropertiesByPom().get("pom.xml").get("target.env"));
        assertTrue(artifactIds(systemOnly, "pom.xml").contains("feature-module"));
        assertEquals(Set.of("dev-profile", "feature-present"), systemOnly.activeProfileIds());

        // Compare directly against Maven 3.9.11 DefaultModelBuilder for user vs system precedence.
        Path pomPath = tempDirectory.resolve("pom.xml");
        Files.writeString(pomPath, pom);
        Properties sysProps = new Properties();
        sysProps.setProperty("env", "development");
        sysProps.setProperty("feature.flag", "enabled");
        Properties usrProps = new Properties();
        usrProps.setProperty("env", "production");
        usrProps.setProperty("feature.flag", "");

        DefaultModelBuildingRequest mavenReq = new DefaultModelBuildingRequest();
        mavenReq.setPomFile(pomPath.toFile());
        mavenReq.setSystemProperties(sysProps);
        mavenReq.setUserProperties(usrProps);
        mavenReq.setValidationLevel(DefaultModelBuildingRequest.VALIDATION_LEVEL_MINIMAL);

        ModelBuildingResult mavenResult = new DefaultModelBuilderFactory().newInstance().build(mavenReq);
        Set<String> mavenArtifacts = mavenResult.getEffectiveModel().getDependencies().stream()
                .map(org.apache.maven.model.Dependency::getArtifactId)
                .collect(Collectors.toSet());
        assertEquals(mavenArtifacts, artifactIds(userOverrides, "pom.xml"));
        assertEquals(
                mavenResult.getEffectiveModel().getProperties().getProperty("target.env"),
                userOverrides.effectivePropertiesByPom().get("pom.xml").get("target.env")
        );
    }

    @Test
    void shouldInheritParentPropertiesAndDependencyManagementAcrossMultiModuleContexts() throws Exception {
        String parentPom = """
                <project xmlns="http://maven.apache.org/POM/4.0.0">
                    <modelVersion>4.0.0</modelVersion>
                    <groupId>com.example</groupId>
                    <artifactId>multi-parent</artifactId>
                    <version>1.0.0</version>
                    <packaging>pom</packaging>

                    <modules>
                        <module>service-a</module>
                        <module>service-b</module>
                    </modules>

                    <properties>
                        <shared.lib.version>1.2.0</shared.lib.version>
                    </properties>

                    <dependencyManagement>
                        <dependencies>
                            <dependency>
                                <groupId>com.example</groupId>
                                <artifactId>shared-lib</artifactId>
                                <version>${shared.lib.version}</version>
                            </dependency>
                        </dependencies>
                    </dependencyManagement>

                    <profiles>
                        <profile>
                            <id>upgrade-shared</id>
                            <properties>
                                <shared.lib.version>2.0.0</shared.lib.version>
                            </properties>
                            <dependencyManagement>
                                <dependencies>
                                    <dependency>
                                        <groupId>com.example</groupId>
                                        <artifactId>profile-managed-lib</artifactId>
                                        <version>3.5.0</version>
                                    </dependency>
                                </dependencies>
                            </dependencyManagement>
                        </profile>
                    </profiles>
                </project>
                """;

        String serviceAPom = """
                <project xmlns="http://maven.apache.org/POM/4.0.0">
                    <modelVersion>4.0.0</modelVersion>
                    <parent>
                        <groupId>com.example</groupId>
                        <artifactId>multi-parent</artifactId>
                        <version>1.0.0</version>
                        <relativePath>../pom.xml</relativePath>
                    </parent>
                    <artifactId>service-a</artifactId>
                    <dependencies>
                        <dependency>
                            <groupId>com.example</groupId>
                            <artifactId>shared-lib</artifactId>
                        </dependency>
                    </dependencies>
                </project>
                """;

        String serviceBPom = """
                <project xmlns="http://maven.apache.org/POM/4.0.0">
                    <modelVersion>4.0.0</modelVersion>
                    <parent>
                        <groupId>com.example</groupId>
                        <artifactId>multi-parent</artifactId>
                        <version>1.0.0</version>
                        <relativePath>../pom.xml</relativePath>
                    </parent>
                    <artifactId>service-b</artifactId>
                    <dependencies>
                        <dependency>
                            <groupId>com.example</groupId>
                            <artifactId>shared-lib</artifactId>
                        </dependency>
                    </dependencies>
                </project>
                """;

        List<BuildFileContent> files = List.of(
                pomFile("pom.xml", parentPom),
                pomFile("service-a/pom.xml", serviceAPom),
                pomFile("service-b/pom.xml", serviceBPom)
        );

        MavenBuildContext baseline = new MavenBuildContext(
                "ctx-baseline", "21.0.8", "Linux", null, "amd64", "6.8.0",
                Map.of(), Map.of(), null, Set.of(), Set.of(), Set.of(), Set.of(), "TEST"
        );
        MavenBuildContext upgraded = new MavenBuildContext(
                "ctx-upgrade", "21.0.8", "Windows 11", null, "amd64", "10.0",
                Map.of(), Map.of(), null, Set.of("upgrade-shared"), Set.of(), Set.of(), Set.of(), "TEST"
        );

        List<ContextEffectiveModelResult> forward = modelBuilder.buildForContexts(files, List.of(baseline, upgraded));
        List<ContextEffectiveModelResult> reverse = modelBuilder.buildForContexts(files, List.of(upgraded, baseline));

        // Verify baseline results match regardless of execution order.
        ContextEffectiveModelResult baseFwd = forward.get(0);
        ContextEffectiveModelResult baseRev = reverse.get(1);
        assertEquals(EffectiveModelStatus.SUCCESS, baseFwd.status());
        assertEquals("1.2.0", findDependency(baseFwd, "service-a/pom.xml", "shared-lib").version());
        assertEquals("1.2.0", findDependency(baseFwd, "service-b/pom.xml", "shared-lib").version());
        assertEquals(baseFwd.dependencies(), baseRev.dependencies());
        assertEquals(baseFwd.managedDependencies(), baseRev.managedDependencies());
        assertEquals(baseFwd.effectivePropertiesByPom(), baseRev.effectivePropertiesByPom());

        // Verify upgraded results match regardless of execution order and carry parent profile management.
        ContextEffectiveModelResult upgFwd = forward.get(1);
        ContextEffectiveModelResult upgRev = reverse.get(0);
        assertEquals(EffectiveModelStatus.SUCCESS, upgFwd.status());
        assertEquals("2.0.0", findDependency(upgFwd, "service-a/pom.xml", "shared-lib").version());
        assertEquals("2.0.0", findDependency(upgFwd, "service-b/pom.xml", "shared-lib").version());
        assertTrue(upgFwd.managedDependencies().stream()
                .anyMatch(m -> "service-a/pom.xml".equals(m.sourceFile())
                        && "profile-managed-lib".equals(m.artifactId())
                        && "3.5.0".equals(m.version())
                        && "PARENT".equals(m.managementSource())));
        assertEquals(upgFwd.dependencies(), upgRev.dependencies());
        assertEquals(upgFwd.managedDependencies(), upgRev.managedDependencies());
        assertEquals(upgFwd.effectivePropertiesByPom(), upgRev.effectivePropertiesByPom());
    }

    @Test
    void shouldPreserveImportedBomFromPomAndProfileWithResolvedVersion() throws Exception {
        String pom = """
                <project xmlns="http://maven.apache.org/POM/4.0.0">
                    <modelVersion>4.0.0</modelVersion>
                    <groupId>com.example</groupId>
                    <artifactId>bom-context-test</artifactId>
                    <version>1.0.0</version>

                    <properties>
                        <jackson.bom.version>2.18.2</jackson.bom.version>
                    </properties>

                    <profiles>
                        <profile>
                            <id>with-jackson-bom</id>
                            <dependencyManagement>
                                <dependencies>
                                    <dependency>
                                        <groupId>com.fasterxml.jackson</groupId>
                                        <artifactId>jackson-bom</artifactId>
                                        <version>${jackson.bom.version}</version>
                                        <type>pom</type>
                                        <scope>import</scope>
                                    </dependency>
                                </dependencies>
                            </dependencyManagement>
                            <dependencies>
                                <dependency>
                                    <groupId>com.fasterxml.jackson.core</groupId>
                                    <artifactId>jackson-databind</artifactId>
                                </dependency>
                            </dependencies>
                        </profile>
                    </profiles>
                </project>
                """;

        List<BuildFileContent> files = List.of(pomFile("pom.xml", pom));

        MavenBuildContext withoutBom = new MavenBuildContext(
                "ctx-no-bom", "21.0.8", "Linux", null, "amd64", "6.8.0",
                Map.of(), Map.of(), null, Set.of(), Set.of(), Set.of(), Set.of(), "TEST"
        );
        MavenBuildContext withBom = new MavenBuildContext(
                "ctx-with-bom", "21.0.8", "Linux", null, "amd64", "6.8.0",
                Map.of(), Map.of(), null, Set.of("with-jackson-bom"), Set.of(), Set.of(), Set.of(), "TEST"
        );

        ContextEffectiveModelResult resultWithout = modelBuilder.buildForContext(files, withoutBom);
        ContextEffectiveModelResult resultWith = modelBuilder.buildForContext(files, withBom);

        assertEquals(EffectiveModelStatus.SUCCESS, resultWithout.status());
        assertTrue(resultWithout.importedBoms().isEmpty());
        assertTrue(resultWithout.dependencies().isEmpty());

        assertEquals(EffectiveModelStatus.SUCCESS, resultWith.status());
        assertEquals(1, resultWith.importedBoms().size());
        ImportedBom bom = resultWith.importedBoms().get(0);
        assertEquals("com.fasterxml.jackson", bom.groupId());
        assertEquals("jackson-bom", bom.artifactId());
        assertEquals("2.18.2", bom.version());
        assertEquals("2.18.2", findDependency(resultWith, "pom.xml", "jackson-databind").version());
        assertEquals("PROFILE", findDependency(resultWith, "pom.xml", "jackson-databind").declarationType());
        assertTrue(resultWith.managedDependencies().stream()
                .anyMatch(m -> "jackson-databind".equals(m.artifactId()) && "2.18.2".equals(m.version())));
    }

    @Test
    void shouldIsolateFailedContextFromHealthyContext() throws Exception {
        String pom = """
                <project xmlns="http://maven.apache.org/POM/4.0.0">
                    <modelVersion>4.0.0</modelVersion>
                    <groupId>com.example</groupId>
                    <artifactId>isolation-app</artifactId>
                    <version>1.0.0</version>

                    <profiles>
                        <profile>
                            <id>broken-range</id>
                            <activation><jdk>[17,21,22]</jdk></activation>
                            <dependencies>
                                <dependency>
                                    <groupId>com.example</groupId>
                                    <artifactId>should-not-appear</artifactId>
                                    <version>1.0.0</version>
                                </dependency>
                            </dependencies>
                        </profile>
                        <profile>
                            <id>healthy</id>
                            <dependencies>
                                <dependency>
                                    <groupId>com.example</groupId>
                                    <artifactId>healthy-lib</artifactId>
                                    <version>1.0.0</version>
                                </dependency>
                            </dependencies>
                        </profile>
                    </profiles>
                </project>
                """;

        List<BuildFileContent> files = List.of(pomFile("pom.xml", pom));

        // Explicitly activating "healthy" short-circuits profile matching for healthy;
        // evaluating broken-range with no explicit activation triggers IllegalArgumentException
        // in JDK range parsing, yielding FAILED for that context only.
        MavenBuildContext failingContext = new MavenBuildContext(
                "ctx-failing", "21.0.8", "Linux", null, "amd64", "6.8.0",
                Map.of(), Map.of(), null, Set.of(), Set.of(), Set.of(), Set.of(), "TEST"
        );
        MavenBuildContext healthyContext = new MavenBuildContext(
                "ctx-healthy", "21.0.8", "Linux", null, "amd64", "6.8.0",
                Map.of(), Map.of(), null, Set.of("healthy"), Set.of("broken-range"), Set.of(), Set.of(), "TEST"
        );

        List<ContextEffectiveModelResult> results =
                modelBuilder.buildForContexts(files, List.of(failingContext, healthyContext));

        assertEquals(2, results.size());

        ContextEffectiveModelResult failed = results.get(0);
        assertEquals("ctx-failing", failed.contextId());
        assertEquals(EffectiveModelStatus.FAILED, failed.status());
        assertNotNull(failed.failureReason());
        assertTrue(failed.diagnostics().stream().anyMatch(d -> "ERROR".equals(d.severity())));

        ContextEffectiveModelResult healthy = results.get(1);
        assertEquals("ctx-healthy", healthy.contextId());
        assertEquals(EffectiveModelStatus.SUCCESS, healthy.status());
        assertNull(healthy.failureReason());
        assertEquals(Set.of("healthy-lib"), artifactIds(healthy, "pom.xml"));
    }

    @Test
    void shouldResolveFileBasedProfileActivationUsingContextProjectDirectory() throws Exception {
        Path moduleDir = tempDirectory.resolve("mod");
        Files.createDirectories(moduleDir);
        Files.createFile(moduleDir.resolve("enable-extra.flag"));

        String pom = """
                <project xmlns="http://maven.apache.org/POM/4.0.0">
                    <modelVersion>4.0.0</modelVersion>
                    <groupId>com.example</groupId>
                    <artifactId>mod</artifactId>
                    <version>1.0.0</version>

                    <profiles>
                        <profile>
                            <id>file-enabled</id>
                            <activation>
                                <file><exists>enable-extra.flag</exists></file>
                            </activation>
                            <dependencies>
                                <dependency>
                                    <groupId>com.example</groupId>
                                    <artifactId>extra-plugin</artifactId>
                                    <version>1.0.0</version>
                                </dependency>
                            </dependencies>
                        </profile>
                    </profiles>
                </project>
                """;

        List<BuildFileContent> files = List.of(pomFile("mod/pom.xml", pom));

        MavenBuildContext withDir = new MavenBuildContext(
                "ctx-with-dir", "21.0.8", "Linux", null, "amd64", "6.8.0",
                Map.of(), Map.of(), tempDirectory, Set.of(), Set.of(), Set.of(), Set.of(), "TEST"
        );
        MavenBuildContext withoutDir = new MavenBuildContext(
                "ctx-no-dir", "21.0.8", "Linux", null, "amd64", "6.8.0",
                Map.of(), Map.of(), null, Set.of(), Set.of(), Set.of(), Set.of(), "TEST"
        );

        ContextEffectiveModelResult resWithDir = modelBuilder.buildForContext(files, withDir);
        ContextEffectiveModelResult resWithoutDir = modelBuilder.buildForContext(files, withoutDir);

        assertEquals(EffectiveModelStatus.SUCCESS, resWithDir.status(),
                () -> "Unexpected status with diagnostics: " + resWithDir.diagnostics());
        assertEquals(Set.of("extra-plugin"), artifactIds(resWithDir, "mod/pom.xml"),
                () -> "Active=" + resWithDir.activeProfileIds() + ", deps=" + resWithDir.dependencies()
                        + ", diagnostics=" + resWithDir.diagnostics());
        assertTrue(artifactIds(resWithoutDir, "mod/pom.xml").isEmpty());
    }
}
