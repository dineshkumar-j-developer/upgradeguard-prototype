package com.upgradeguard.dependency.graph;

import com.upgradeguard.dependency.discovery.BuildFileContent;
import com.upgradeguard.dependency.discovery.BuildTool;
import com.upgradeguard.dependency.discovery.DependencyFileRole;
import com.upgradeguard.dependency.discovery.EffectiveRepository;
import com.upgradeguard.dependency.discovery.MavenBuildContext;
import com.upgradeguard.dependency.discovery.MavenEffectiveModelBuilder;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

class MavenDependencyGraphServiceTest {

    @TempDir
    Path tempDir;

    private Path fixtureRepo;
    private Path localRepo;
    private MavenResolverConfiguration fixtureConfig;
    private MavenDependencyGraphService graphService;

    @BeforeEach
    void setUp() throws IOException {
        fixtureRepo = tempDir.resolve("fixture-remote-repo");
        localRepo = tempDir.resolve("isolated-local-repo");
        Files.createDirectories(fixtureRepo);
        Files.createDirectories(localRepo);

        fixtureConfig = MavenResolverConfiguration.localFixtureRepositories(
                localRepo,
                List.of(new EffectiveRepository(
                        "fixture",
                        fixtureRepo.toUri().toString(),
                        "default",
                        true,
                        true
                ))
        );

        graphService = new MavenDependencyGraphService(new MavenEffectiveModelBuilder());
        seedFixtureRepository();
    }

    private void seedFixtureRepository() throws IOException {
        // 1. Leaf artifact: leaf-only:1.0.0 (no transitive deps)
        publishArtifact("com.fixture", "leaf-only", "1.0.0", "");

        // 2. Shared artifact versions for diamond & nearest-definition mediation:
        publishArtifact("com.fixture", "common-util", "1.0.0", "");
        publishArtifact("com.fixture", "common-util", "2.0.0", "");
        publishArtifact("com.fixture", "common-util", "3.0.0", "");

        // 3. Deeper transitive leaf:
        publishArtifact("com.fixture", "deep-leaf", "1.0.0", "");

        // 4. mid-a:1.0.0 -> common-util:1.0.0 (compile) + optional-lib:1.0.0 (optional) + test-only-dep:1.0.0 (test) + provided-dep:1.0.0 (provided)
        publishArtifact("com.fixture", "optional-lib", "1.0.0", "");
        publishArtifact("com.fixture", "test-only-dep", "1.0.0", "");
        publishArtifact("com.fixture", "provided-dep", "1.0.0", "");
        publishArtifact("com.fixture", "mid-a", "1.0.0", """
                <dependencies>
                    <dependency>
                        <groupId>com.fixture</groupId>
                        <artifactId>common-util</artifactId>
                        <version>1.0.0</version>
                    </dependency>
                    <dependency>
                        <groupId>com.fixture</groupId>
                        <artifactId>optional-lib</artifactId>
                        <version>1.0.0</version>
                        <optional>true</optional>
                    </dependency>
                    <dependency>
                        <groupId>com.fixture</groupId>
                        <artifactId>test-only-dep</artifactId>
                        <version>1.0.0</version>
                        <scope>test</scope>
                    </dependency>
                    <dependency>
                        <groupId>com.fixture</groupId>
                        <artifactId>provided-dep</artifactId>
                        <version>1.0.0</version>
                        <scope>provided</scope>
                    </dependency>
                </dependencies>
                """);

        // 5. mid-b:1.0.0 -> mid-b-inner:1.0.0 -> common-util:2.0.0
        publishArtifact("com.fixture", "mid-b-inner", "1.0.0", """
                <dependencies>
                    <dependency>
                        <groupId>com.fixture</groupId>
                        <artifactId>common-util</artifactId>
                        <version>2.0.0</version>
                    </dependency>
                    <dependency>
                        <groupId>com.fixture</groupId>
                        <artifactId>deep-leaf</artifactId>
                        <version>1.0.0</version>
                    </dependency>
                </dependencies>
                """);
        publishArtifact("com.fixture", "mid-b", "1.0.0", """
                <dependencies>
                    <dependency>
                        <groupId>com.fixture</groupId>
                        <artifactId>mid-b-inner</artifactId>
                        <version>1.0.0</version>
                    </dependency>
                </dependencies>
                """);

        // 6. runtime-holder:1.0.0 -> common-util:1.0.0 (for scope propagation check)
        publishArtifact("com.fixture", "runtime-holder", "1.0.0", """
                <dependencies>
                    <dependency>
                        <groupId>com.fixture</groupId>
                        <artifactId>common-util</artifactId>
                        <version>1.0.0</version>
                        <scope>compile</scope>
                    </dependency>
                </dependencies>
                """);

        // 7. Relocated artifact: old-util:1.0.0 -> common-util:2.0.0
        publishRelocatedArtifact("com.fixture", "old-util", "1.0.0", "com.fixture", "common-util", "2.0.0");

        // 8. Context-specific libs
        publishArtifact("com.fixture", "linux-ext", "1.0.0", """
                <dependencies>
                    <dependency>
                        <groupId>com.fixture</groupId>
                        <artifactId>leaf-only</artifactId>
                        <version>1.0.0</version>
                    </dependency>
                </dependencies>
                """);
        publishArtifact("com.fixture", "windows-ext", "1.0.0", "");
    }

    private void publishArtifact(String groupId, String artifactId, String version, String body) throws IOException {
        Path dir = fixtureRepo.resolve(groupId.replace('.', '/')).resolve(artifactId).resolve(version);
        Files.createDirectories(dir);
        String pom = """
                <project xmlns="http://maven.apache.org/POM/4.0.0">
                    <modelVersion>4.0.0</modelVersion>
                    <groupId>%s</groupId>
                    <artifactId>%s</artifactId>
                    <version>%s</version>
                    <packaging>jar</packaging>
                    %s
                </project>
                """.formatted(groupId, artifactId, version, body);
        Path pomPath = dir.resolve(artifactId + "-" + version + ".pom");
        byte[] pomBytes = pom.getBytes(StandardCharsets.UTF_8);
        Files.write(pomPath, pomBytes);
        Files.writeString(dir.resolve(artifactId + "-" + version + ".pom.sha1"), sha1(pomBytes));

        Path jarPath = dir.resolve(artifactId + "-" + version + ".jar");
        byte[] jarBytes = new byte[]{0x50, 0x4B, 0x05, 0x06};
        Files.write(jarPath, jarBytes);
        Files.writeString(dir.resolve(artifactId + "-" + version + ".jar.sha1"), sha1(jarBytes));
    }

    private void publishRelocatedArtifact(
            String groupId, String artifactId, String version,
            String targetGroup, String targetArtifact, String targetVersion
    ) throws IOException {
        Path dir = fixtureRepo.resolve(groupId.replace('.', '/')).resolve(artifactId).resolve(version);
        Files.createDirectories(dir);
        String pom = """
                <project xmlns="http://maven.apache.org/POM/4.0.0">
                    <modelVersion>4.0.0</modelVersion>
                    <groupId>%s</groupId>
                    <artifactId>%s</artifactId>
                    <version>%s</version>
                    <distributionManagement>
                        <relocation>
                            <groupId>%s</groupId>
                            <artifactId>%s</artifactId>
                            <version>%s</version>
                        </relocation>
                    </distributionManagement>
                </project>
                """.formatted(groupId, artifactId, version, targetGroup, targetArtifact, targetVersion);
        Path pomPath = dir.resolve(artifactId + "-" + version + ".pom");
        byte[] pomBytes = pom.getBytes(StandardCharsets.UTF_8);
        Files.write(pomPath, pomBytes);
        Files.writeString(dir.resolve(artifactId + "-" + version + ".pom.sha1"), sha1(pomBytes));
    }

    private String sha1(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-1").digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-1 not available", e);
        }
    }

    private BuildFileContent pom(String path, String xml) {
        return new BuildFileContent(
                "pom.xml",
                path,
                BuildTool.MAVEN,
                "pom.xml".equals(path) ? DependencyFileRole.ROOT_BUILD : DependencyFileRole.MODULE_BUILD,
                xml
        );
    }

    private MavenBuildContext ctx(String id, String jdk, String osName, Set<String> active, Set<String> inactive) {
        return new MavenBuildContext(
                id, jdk, osName, null, "amd64", "10.0",
                Map.of(), Map.of(), null, active, inactive, Set.of(), Set.of(), "TEST"
        );
    }

    private DependencyNodeInfo findNode(ModuleDependencyGraph graph, String artifactId) {
        return graph.nodes().stream()
                .filter(n -> artifactId.equals(n.artifactId()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Node not found: " + artifactId + " in " + graph.nodes()));
    }

    private Set<String> nodeArtifactIds(ModuleDependencyGraph graph) {
        return graph.nodes().stream().map(DependencyNodeInfo::artifactId).collect(Collectors.toSet());
    }

    @Test
    void shouldResolveDirectDependencyWithNoTransitiveDependencies() throws Exception {
        List<BuildFileContent> files = List.of(pom("pom.xml", """
                <project xmlns="http://maven.apache.org/POM/4.0.0">
                    <modelVersion>4.0.0</modelVersion>
                    <groupId>com.app</groupId><artifactId>direct-only</artifactId><version>1.0.0</version>
                    <dependencies>
                        <dependency>
                            <groupId>com.fixture</groupId><artifactId>leaf-only</artifactId><version>1.0.0</version>
                        </dependency>
                    </dependencies>
                </project>
                """));

        ContextDependencyGraphResult result = graphService.resolveForContext(
                files, ctx("c1", "21.0.8", "Linux", Set.of(), Set.of()), fixtureConfig
        );

        assertEquals(ResolutionStatus.SUCCESS, result.status());
        ModuleDependencyGraph graph = result.moduleGraphs().get(0);
        assertEquals(1, graph.nodes().size());
        DependencyNodeInfo leaf = findNode(graph, "leaf-only");
        assertEquals("1.0.0", leaf.version());
        assertTrue(leaf.direct());
        assertEquals(1, leaf.minDepth());
        assertTrue(leaf.resolved());
        assertEquals(1, graph.edges().size());
        assertEquals(DependencyEdgeOutcome.SELECTED, graph.edges().get(0).outcome());
        assertTrue(graph.conflicts().isEmpty());
    }

    @Test
    void shouldResolveMultipleTransitiveDependenciesWithPathsAndDepth() throws Exception {
        List<BuildFileContent> files = List.of(pom("pom.xml", """
                <project xmlns="http://maven.apache.org/POM/4.0.0">
                    <modelVersion>4.0.0</modelVersion>
                    <groupId>com.app</groupId><artifactId>transitive-app</artifactId><version>1.0.0</version>
                    <dependencies>
                        <dependency>
                            <groupId>com.fixture</groupId><artifactId>mid-b</artifactId><version>1.0.0</version>
                        </dependency>
                    </dependencies>
                </project>
                """));

        ModuleDependencyGraph graph = graphService.resolveForContext(
                files, ctx("c1", "21.0.8", "Linux", Set.of(), Set.of()), fixtureConfig
        ).moduleGraphs().get(0);

        assertEquals(ResolutionStatus.SUCCESS, graph.status());
        assertEquals(Set.of("mid-b", "mid-b-inner", "common-util", "deep-leaf"), nodeArtifactIds(graph));

        DependencyNodeInfo midB = findNode(graph, "mid-b");
        assertTrue(midB.direct());
        assertEquals(1, midB.minDepth());

        DependencyNodeInfo inner = findNode(graph, "mid-b-inner");
        assertFalse(inner.direct());
        assertEquals(2, inner.minDepth());

        DependencyNodeInfo common = findNode(graph, "common-util");
        assertFalse(common.direct());
        assertEquals(3, common.minDepth());
        assertEquals("2.0.0", common.version());
        assertEquals(4, common.paths().get(0).size());
    }

    @Test
    void shouldHandleTwoPathsAndApplyMavenNearestDefinitionMediation() throws Exception {
        // mid-a -> common-util:1.0.0 (depth 2) wins over mid-b -> mid-b-inner -> common-util:2.0.0 (depth 3).
        List<BuildFileContent> files = List.of(pom("pom.xml", """
                <project xmlns="http://maven.apache.org/POM/4.0.0">
                    <modelVersion>4.0.0</modelVersion>
                    <groupId>com.app</groupId><artifactId>mediation-app</artifactId><version>1.0.0</version>
                    <dependencies>
                        <dependency>
                            <groupId>com.fixture</groupId><artifactId>mid-b</artifactId><version>1.0.0</version>
                        </dependency>
                        <dependency>
                            <groupId>com.fixture</groupId><artifactId>mid-a</artifactId><version>1.0.0</version>
                        </dependency>
                    </dependencies>
                </project>
                """));

        ModuleDependencyGraph graph = graphService.resolveForContext(
                files, ctx("c1", "21.0.8", "Linux", Set.of(), Set.of()), fixtureConfig
        ).moduleGraphs().get(0);

        assertEquals(ResolutionStatus.SUCCESS, graph.status());
        DependencyNodeInfo common = findNode(graph, "common-util");
        assertEquals("1.0.0", common.version());
        assertEquals(2, common.minDepth());

        assertFalse(graph.conflicts().isEmpty());
        DependencyConflictInfo conflict = graph.conflicts().stream()
                .filter(c -> c.artifactKey().startsWith("com.fixture:common-util"))
                .findFirst()
                .orElseThrow();
        assertEquals("1.0.0", conflict.selectedVersion());
        assertEquals("2.0.0", conflict.omittedVersion());
        assertTrue(conflict.reason().contains("nearest"));

        assertTrue(graph.edges().stream().anyMatch(e ->
                "common-util".equals(e.artifactId())
                        && e.outcome() == DependencyEdgeOutcome.OMITTED_FOR_CONFLICT
                        && "1.0.0".equals(e.winnerVersion())));
    }

    @Test
    void shouldApplyDependencyManagementOverrideOnTransitiveVersion() throws Exception {
        List<BuildFileContent> files = List.of(pom("pom.xml", """
                <project xmlns="http://maven.apache.org/POM/4.0.0">
                    <modelVersion>4.0.0</modelVersion>
                    <groupId>com.app</groupId><artifactId>dep-mgmt-app</artifactId><version>1.0.0</version>
                    <dependencyManagement>
                        <dependencies>
                            <dependency>
                                <groupId>com.fixture</groupId><artifactId>common-util</artifactId><version>3.0.0</version>
                            </dependency>
                        </dependencies>
                    </dependencyManagement>
                    <dependencies>
                        <dependency>
                            <groupId>com.fixture</groupId><artifactId>mid-a</artifactId><version>1.0.0</version>
                        </dependency>
                    </dependencies>
                </project>
                """));

        ModuleDependencyGraph graph = graphService.resolveForContext(
                files, ctx("c1", "21.0.8", "Linux", Set.of(), Set.of()), fixtureConfig
        ).moduleGraphs().get(0);

        assertEquals(ResolutionStatus.SUCCESS, graph.status());
        DependencyNodeInfo common = findNode(graph, "common-util");
        assertEquals("3.0.0", common.version());
        assertTrue(common.managedVersion());

        DependencyEdgeInfo edge = graph.edges().stream()
                .filter(e -> "common-util".equals(e.artifactId()))
                .findFirst()
                .orElseThrow();
        assertEquals("1.0.0", edge.declaredVersion());
        assertEquals("3.0.0", edge.resolvedVersion());
    }

    @Test
    void shouldExcludeTransitiveDependencyWhenExclusionIsDeclared() throws Exception {
        List<BuildFileContent> files = List.of(pom("pom.xml", """
                <project xmlns="http://maven.apache.org/POM/4.0.0">
                    <modelVersion>4.0.0</modelVersion>
                    <groupId>com.app</groupId><artifactId>exclusion-app</artifactId><version>1.0.0</version>
                    <dependencies>
                        <dependency>
                            <groupId>com.fixture</groupId><artifactId>mid-b</artifactId><version>1.0.0</version>
                            <exclusions>
                                <exclusion>
                                    <groupId>com.fixture</groupId><artifactId>deep-leaf</artifactId>
                                </exclusion>
                            </exclusions>
                        </dependency>
                    </dependencies>
                </project>
                """));

        ModuleDependencyGraph graph = graphService.resolveForContext(
                files, ctx("c1", "21.0.8", "Linux", Set.of(), Set.of()), fixtureConfig
        ).moduleGraphs().get(0);

        assertEquals(ResolutionStatus.SUCCESS, graph.status());
        assertEquals(Set.of("mid-b", "mid-b-inner", "common-util"), nodeArtifactIds(graph));
        assertFalse(nodeArtifactIds(graph).contains("deep-leaf"));
    }

    @Test
    void shouldOmitTransitiveOptionalTestAndProvidedDependenciesWhileKeepingDirectOnes() throws Exception {
        List<BuildFileContent> files = List.of(pom("pom.xml", """
                <project xmlns="http://maven.apache.org/POM/4.0.0">
                    <modelVersion>4.0.0</modelVersion>
                    <groupId>com.app</groupId><artifactId>optional-scope-app</artifactId><version>1.0.0</version>
                    <dependencies>
                        <dependency>
                            <groupId>com.fixture</groupId><artifactId>mid-a</artifactId><version>1.0.0</version>
                        </dependency>
                        <dependency>
                            <groupId>com.fixture</groupId><artifactId>leaf-only</artifactId><version>1.0.0</version>
                            <optional>true</optional>
                        </dependency>
                    </dependencies>
                </project>
                """));

        ModuleDependencyGraph graph = graphService.resolveForContext(
                files, ctx("c1", "21.0.8", "Linux", Set.of(), Set.of()), fixtureConfig
        ).moduleGraphs().get(0);

        assertEquals(ResolutionStatus.SUCCESS, graph.status());
        Set<String> artifacts = nodeArtifactIds(graph);
        assertEquals(Set.of("mid-a", "common-util", "leaf-only"), artifacts);
        assertFalse(artifacts.contains("optional-lib"));
        assertFalse(artifacts.contains("test-only-dep"));
        assertFalse(artifacts.contains("provided-dep"));
        assertTrue(findNode(graph, "leaf-only").optional());
    }

    @Test
    void shouldPropagateDependencyScopeFromParentToTransitiveDependency() throws Exception {
        List<BuildFileContent> files = List.of(pom("pom.xml", """
                <project xmlns="http://maven.apache.org/POM/4.0.0">
                    <modelVersion>4.0.0</modelVersion>
                    <groupId>com.app</groupId><artifactId>scope-prop-app</artifactId><version>1.0.0</version>
                    <dependencies>
                        <dependency>
                            <groupId>com.fixture</groupId><artifactId>runtime-holder</artifactId><version>1.0.0</version>
                            <scope>runtime</scope>
                        </dependency>
                    </dependencies>
                </project>
                """));

        ModuleDependencyGraph graph = graphService.resolveForContext(
                files, ctx("c1", "21.0.8", "Linux", Set.of(), Set.of()), fixtureConfig
        ).moduleGraphs().get(0);

        assertEquals(ResolutionStatus.SUCCESS, graph.status());
        DependencyNodeInfo common = findNode(graph, "common-util");
        assertEquals("runtime", common.scope());

        DependencyEdgeInfo edge = graph.edges().stream()
                .filter(e -> "common-util".equals(e.artifactId()))
                .findFirst()
                .orElseThrow();
        assertEquals("runtime", edge.scope());
        assertEquals("compile", edge.originalScope());
    }

    @Test
    void shouldInheritParentPomDependencyManagementInResolvedGraph() throws Exception {
        String parentPom = """
                <project xmlns="http://maven.apache.org/POM/4.0.0">
                    <modelVersion>4.0.0</modelVersion>
                    <groupId>com.app</groupId><artifactId>parent</artifactId><version>1.0.0</version>
                    <packaging>pom</packaging>
                    <dependencyManagement>
                        <dependencies>
                            <dependency>
                                <groupId>com.fixture</groupId><artifactId>common-util</artifactId><version>3.0.0</version>
                            </dependency>
                        </dependencies>
                    </dependencyManagement>
                </project>
                """;
        String childPom = """
                <project xmlns="http://maven.apache.org/POM/4.0.0">
                    <modelVersion>4.0.0</modelVersion>
                    <parent>
                        <groupId>com.app</groupId><artifactId>parent</artifactId><version>1.0.0</version>
                        <relativePath>../pom.xml</relativePath>
                    </parent>
                    <artifactId>child</artifactId>
                    <dependencies>
                        <dependency>
                            <groupId>com.fixture</groupId><artifactId>mid-a</artifactId><version>1.0.0</version>
                        </dependency>
                    </dependencies>
                </project>
                """;

        ContextDependencyGraphResult result = graphService.resolveForContext(
                List.of(pom("pom.xml", parentPom), pom("child/pom.xml", childPom)),
                ctx("c1", "21.0.8", "Linux", Set.of(), Set.of()),
                fixtureConfig
        );

        assertEquals(ResolutionStatus.SUCCESS, result.status());
        ModuleDependencyGraph childGraph = result.moduleGraphs().stream()
                .filter(g -> "child/pom.xml".equals(g.sourceFile()))
                .findFirst()
                .orElseThrow();
        assertEquals("3.0.0", findNode(childGraph, "common-util").version());
        assertTrue(findNode(childGraph, "common-util").managedVersion());
    }

    @Test
    void shouldHandleRelocatedArtifacts() throws Exception {
        List<BuildFileContent> files = List.of(pom("pom.xml", """
                <project xmlns="http://maven.apache.org/POM/4.0.0">
                    <modelVersion>4.0.0</modelVersion>
                    <groupId>com.app</groupId><artifactId>relocation-app</artifactId><version>1.0.0</version>
                    <dependencies>
                        <dependency>
                            <groupId>com.fixture</groupId><artifactId>old-util</artifactId><version>1.0.0</version>
                        </dependency>
                    </dependencies>
                </project>
                """));

        ModuleDependencyGraph graph = graphService.resolveForContext(
                files, ctx("c1", "21.0.8", "Linux", Set.of(), Set.of()), fixtureConfig
        ).moduleGraphs().get(0);

        assertEquals(ResolutionStatus.SUCCESS, graph.status());
        DependencyNodeInfo common = findNode(graph, "common-util");
        assertEquals("2.0.0", common.version());
        assertTrue(common.relocatedFrom().stream().anyMatch(r -> r.contains("old-util")));
        assertTrue(graph.edges().stream().anyMatch(e -> e.outcome() == DependencyEdgeOutcome.RELOCATED));
    }

    @Test
    void shouldProduceDifferentResolvedGraphsAcrossBuildContextsWithoutInterference() throws Exception {
        List<BuildFileContent> files = List.of(pom("pom.xml", """
                <project xmlns="http://maven.apache.org/POM/4.0.0">
                    <modelVersion>4.0.0</modelVersion>
                    <groupId>com.app</groupId><artifactId>multi-ctx-app</artifactId><version>1.0.0</version>
                    <dependencies>
                        <dependency>
                            <groupId>com.fixture</groupId><artifactId>mid-a</artifactId><version>1.0.0</version>
                        </dependency>
                    </dependencies>
                    <profiles>
                        <profile>
                            <id>linux-profile</id>
                            <activation><os><family>unix</family></os></activation>
                            <dependencies>
                                <dependency>
                                    <groupId>com.fixture</groupId><artifactId>linux-ext</artifactId><version>1.0.0</version>
                                </dependency>
                            </dependencies>
                        </profile>
                        <profile>
                            <id>windows-profile</id>
                            <activation><os><family>windows</family></os></activation>
                            <dependencies>
                                <dependency>
                                    <groupId>com.fixture</groupId><artifactId>windows-ext</artifactId><version>1.0.0</version>
                                </dependency>
                            </dependencies>
                        </profile>
                    </profiles>
                </project>
                """));

        MavenBuildContext linuxCtx = ctx("linux-prod", "21.0.8", "Linux", Set.of(), Set.of());
        MavenBuildContext winCtx = ctx("win-dev", "17.0.12", "Windows 11", Set.of(), Set.of());

        List<ContextDependencyGraphResult> forward =
                graphService.resolveForContexts(files, List.of(linuxCtx, winCtx), fixtureConfig);
        List<ContextDependencyGraphResult> reverse =
                graphService.resolveForContexts(files, List.of(winCtx, linuxCtx), fixtureConfig);

        ContextDependencyGraphResult linuxRes = forward.get(0);
        ContextDependencyGraphResult winRes = forward.get(1);

        assertEquals(ResolutionStatus.SUCCESS, linuxRes.status());
        assertEquals(ResolutionStatus.SUCCESS, winRes.status());
        assertEquals(Set.of("mid-a", "common-util", "linux-ext", "leaf-only"),
                nodeArtifactIds(linuxRes.moduleGraphs().get(0)));
        assertEquals(Set.of("mid-a", "common-util", "windows-ext"),
                nodeArtifactIds(winRes.moduleGraphs().get(0)));

        // Order-independent deterministic graphs:
        assertEquals(linuxRes.moduleGraphs(), reverse.get(1).moduleGraphs());
        assertEquals(winRes.moduleGraphs(), reverse.get(0).moduleGraphs());
    }

    @Test
    void shouldIsolateFailedResolutionContextAndReportMissingArtifactsClearly() throws Exception {
        List<BuildFileContent> files = List.of(pom("pom.xml", """
                <project xmlns="http://maven.apache.org/POM/4.0.0">
                    <modelVersion>4.0.0</modelVersion>
                    <groupId>com.app</groupId><artifactId>missing-art-app</artifactId><version>1.0.0</version>
                    <dependencies>
                        <dependency>
                            <groupId>com.fixture</groupId><artifactId>leaf-only</artifactId><version>1.0.0</version>
                        </dependency>
                    </dependencies>
                    <profiles>
                        <profile>
                            <id>broken-dep</id>
                            <dependencies>
                                <dependency>
                                    <groupId>com.fixture</groupId><artifactId>does-not-exist</artifactId><version>9.9.9</version>
                                </dependency>
                            </dependencies>
                        </profile>
                    </profiles>
                </project>
                """));

        MavenBuildContext broken = ctx("ctx-broken", "21.0.8", "Linux", Set.of("broken-dep"), Set.of());
        MavenBuildContext healthy = ctx("ctx-healthy", "21.0.8", "Linux", Set.of(), Set.of("broken-dep"));

        List<ContextDependencyGraphResult> results =
                graphService.resolveForContexts(files, List.of(broken, healthy), fixtureConfig);

        ContextDependencyGraphResult brokenRes = results.get(0);
        assertEquals("ctx-broken", brokenRes.contextId());
        assertEquals(ResolutionStatus.PARTIAL, brokenRes.status());
        ModuleDependencyGraph brokenGraph = brokenRes.moduleGraphs().get(0);
        assertFalse(brokenGraph.unresolvedArtifacts().isEmpty());
        assertTrue(brokenGraph.unresolvedArtifacts().stream()
                .anyMatch(u -> u.coordinate().contains("does-not-exist")));
        assertTrue(brokenGraph.diagnostics().stream().anyMatch(d -> "ERROR".equals(d.severity())));

        ContextDependencyGraphResult healthyRes = results.get(1);
        assertEquals("ctx-healthy", healthyRes.contextId());
        assertEquals(ResolutionStatus.SUCCESS, healthyRes.status());
        assertEquals(Set.of("leaf-only"), nodeArtifactIds(healthyRes.moduleGraphs().get(0)));
        assertTrue(healthyRes.moduleGraphs().get(0).unresolvedArtifacts().isEmpty());
    }

    @Test
    void shouldDistinguishUnsupportedRepositoryProtocolFromMissingArtifacts() throws Exception {
        List<BuildFileContent> files = List.of(pom("pom.xml", """
                <project xmlns="http://maven.apache.org/POM/4.0.0">
                    <modelVersion>4.0.0</modelVersion>
                    <groupId>com.app</groupId><artifactId>unsupported-repo-app</artifactId><version>1.0.0</version>
                    <repositories>
                        <repository>
                            <id>disallowed-file-repo</id>
                            <url>file:///tmp/untrusted-repo</url>
                        </repository>
                        <repository>
                            <id>unknown-scheme-repo</id>
                            <url>s3://private-bucket/maven</url>
                        </repository>
                    </repositories>
                    <dependencies>
                        <dependency>
                            <groupId>com.fixture</groupId><artifactId>leaf-only</artifactId><version>1.0.0</version>
                        </dependency>
                    </dependencies>
                </project>
                """));

        MavenResolverConfiguration configAllowPomRepos = new MavenResolverConfiguration(
                localRepo,
                fixtureConfig.additionalRepositories(),
                false,
                true,
                false,
                false,
                5_000,
                10_000,
                50
        );

        ContextDependencyGraphResult result = graphService.resolveForContext(
                files, ctx("c1", "21.0.8", "Linux", Set.of(), Set.of()), configAllowPomRepos
        );

        assertEquals(ResolutionStatus.SUCCESS, result.status());
        assertTrue(result.diagnostics().stream()
                .anyMatch(d -> "WARNING".equals(d.severity()) && d.message().contains("disallowed-file-repo")));
        assertTrue(result.diagnostics().stream()
                .anyMatch(d -> "WARNING".equals(d.severity()) && d.message().contains("unknown-scheme-repo")));
    }

    @Test
    void shouldProduceDeterministicJsonSerializationAcrossRepeatedRuns() throws Exception {
        List<BuildFileContent> files = List.of(pom("pom.xml", """
                <project xmlns="http://maven.apache.org/POM/4.0.0">
                    <modelVersion>4.0.0</modelVersion>
                    <groupId>com.app</groupId><artifactId>deterministic-app</artifactId><version>1.0.0</version>
                    <dependencies>
                        <dependency>
                            <groupId>com.fixture</groupId><artifactId>mid-b</artifactId><version>1.0.0</version>
                        </dependency>
                        <dependency>
                            <groupId>com.fixture</groupId><artifactId>mid-a</artifactId><version>1.0.0</version>
                        </dependency>
                    </dependencies>
                </project>
                """));

        MavenBuildContext context = ctx("c-det", "21.0.8", "Linux", Set.of(), Set.of());
        ObjectMapper mapper = new ObjectMapper();

        String json1 = mapper.writeValueAsString(
                graphService.resolveForContext(files, context, fixtureConfig).moduleGraphs()
        );
        String json2 = mapper.writeValueAsString(
                graphService.resolveForContext(files, context, fixtureConfig).moduleGraphs()
        );

        assertEquals(json1, json2);
    }

    @Test
    void shouldFailClearlyWhenDirectDependencyHasNoResolvedVersion() throws Exception {
        List<BuildFileContent> files = List.of(pom("pom.xml", """
                <project xmlns="http://maven.apache.org/POM/4.0.0">
                    <modelVersion>4.0.0</modelVersion>
                    <groupId>com.app</groupId><artifactId>missing-ver-app</artifactId><version>1.0.0</version>
                    <dependencies>
                        <dependency>
                            <groupId>com.fixture</groupId><artifactId>leaf-only</artifactId>
                        </dependency>
                    </dependencies>
                </project>
                """));

        ContextDependencyGraphResult result = graphService.resolveForContext(
                files, ctx("c1", "21.0.8", "Linux", Set.of(), Set.of()), fixtureConfig
        );

        assertEquals(ResolutionStatus.FAILED, result.status());
        ModuleDependencyGraph graph = result.moduleGraphs().get(0);
        assertTrue(graph.unresolvedArtifacts().stream()
                .anyMatch(u -> u.coordinate().contains("leaf-only") && u.reason().contains("no resolved version")));
    }

    @Test
    void shouldStopTraversalAndMarkPartialWhenMaxDepthIsExceeded() throws Exception {
        List<BuildFileContent> files = List.of(pom("pom.xml", """
                <project xmlns="http://maven.apache.org/POM/4.0.0">
                    <modelVersion>4.0.0</modelVersion>
                    <groupId>com.app</groupId><artifactId>depth-limit-app</artifactId><version>1.0.0</version>
                    <dependencies>
                        <dependency>
                            <groupId>com.fixture</groupId><artifactId>mid-b</artifactId><version>1.0.0</version>
                        </dependency>
                    </dependencies>
                </project>
                """));

        MavenResolverConfiguration shallowConfig = new MavenResolverConfiguration(
                localRepo,
                fixtureConfig.additionalRepositories(),
                false,
                false,
                false,
                false,
                5_000,
                10_000,
                1
        );

        ContextDependencyGraphResult result = graphService.resolveForContext(
                files, ctx("c-shallow", "21.0.8", "Linux", Set.of(), Set.of()), shallowConfig
        );

        assertEquals(ResolutionStatus.PARTIAL, result.status());
        ModuleDependencyGraph graph = result.moduleGraphs().get(0);
        assertTrue(graph.edges().stream().anyMatch(e -> e.outcome() == DependencyEdgeOutcome.DEPTH_LIMIT_EXCEEDED));
        assertTrue(graph.diagnostics().stream().anyMatch(d -> d.message().contains("Maximum dependency depth")));
    }

    @Test
    void shouldResolveImportedBomManagedVersionsIntoTransitiveGraph() throws Exception {
        // Real imported BOM from Maven Central (jackson-bom:2.18.2) is verified in
        // MavenCentralGraphIntegrationTest (@Tag("network")). Here we verify the
        // offline equivalent: managed dependency versions injected from a BOM-like
        // parent POM override transitive dependency versions during resolution.
        String bomParent = """
                <project xmlns="http://maven.apache.org/POM/4.0.0">
                    <modelVersion>4.0.0</modelVersion>
                    <groupId>com.app</groupId><artifactId>bom-parent</artifactId><version>1.0.0</version>
                    <packaging>pom</packaging>
                    <dependencyManagement>
                        <dependencies>
                            <dependency>
                                <groupId>com.fixture</groupId><artifactId>common-util</artifactId><version>3.0.0</version>
                            </dependency>
                            <dependency>
                                <groupId>com.fixture</groupId><artifactId>mid-a</artifactId><version>1.0.0</version>
                            </dependency>
                        </dependencies>
                    </dependencyManagement>
                </project>
                """;
        String appPom = """
                <project xmlns="http://maven.apache.org/POM/4.0.0">
                    <modelVersion>4.0.0</modelVersion>
                    <parent>
                        <groupId>com.app</groupId><artifactId>bom-parent</artifactId><version>1.0.0</version>
                        <relativePath>../pom.xml</relativePath>
                    </parent>
                    <artifactId>bom-app</artifactId>
                    <dependencies>
                        <dependency>
                            <groupId>com.fixture</groupId><artifactId>mid-a</artifactId>
                        </dependency>
                    </dependencies>
                </project>
                """;

        ContextDependencyGraphResult result = graphService.resolveForContext(
                List.of(pom("pom.xml", bomParent), pom("app/pom.xml", appPom)),
                ctx("c-bom", "21.0.8", "Linux", Set.of(), Set.of()),
                fixtureConfig
        );

        assertEquals(ResolutionStatus.SUCCESS, result.status());
        ModuleDependencyGraph appGraph = result.moduleGraphs().stream()
                .filter(g -> "app/pom.xml".equals(g.sourceFile()))
                .findFirst()
                .orElseThrow();
        assertEquals("1.0.0", findNode(appGraph, "mid-a").version());
        assertEquals("3.0.0", findNode(appGraph, "common-util").version());
        assertTrue(findNode(appGraph, "common-util").managedVersion());
    }
}
