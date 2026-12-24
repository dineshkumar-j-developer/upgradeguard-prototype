package com.upgradeguard.dependency.upgrade;

import com.upgradeguard.dependency.discovery.BuildContextGenerationRequest;
import com.upgradeguard.dependency.discovery.BuildFileContent;
import com.upgradeguard.dependency.discovery.BuildTool;
import com.upgradeguard.dependency.discovery.DependencyFileRole;
import com.upgradeguard.dependency.discovery.EffectiveRepository;
import com.upgradeguard.dependency.discovery.MavenBuildContextGenerator;
import com.upgradeguard.dependency.discovery.MavenEffectiveModelBuilder;
import com.upgradeguard.dependency.discovery.MavenProfileActivationEvaluator;
import com.upgradeguard.dependency.discovery.MavenProfileDiscovery;
import com.upgradeguard.dependency.discovery.SupportedEnvironment;
import com.upgradeguard.dependency.graph.MavenDependencyGraphService;
import com.upgradeguard.dependency.graph.MavenResolverConfiguration;
import com.upgradeguard.dependency.graph.ResolutionStatus;
import com.upgradeguard.dependency.reduction.ContextReductionResult;
import com.upgradeguard.dependency.reduction.ContextReductionService;
import com.upgradeguard.dependency.signature.ImpactSignatureGenerator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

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

import static org.junit.jupiter.api.Assertions.*;

/**
 * Full end-to-end Milestone 1 + Milestone 2 vertical slice integration test
 * using a controlled local fixture Maven repository.
 */
class UpgradeAnalysisServiceIntegrationTest {

    @TempDir
    Path tempDir;

    private MavenResolverConfiguration resolverConfig;
    private UpgradeAnalysisService analysisService;

    @BeforeEach
    void setUp() throws IOException {
        Path fixtureRepo = tempDir.resolve("fixture-repo");
        Path localRepo = tempDir.resolve("isolated-m2");
        Files.createDirectories(fixtureRepo);
        Files.createDirectories(localRepo);

        // target-lib:1.0.0 -> helper:1.0.0
        publishArtifact(fixtureRepo, "com.fixture", "helper", "1.0.0", "");
        publishArtifact(fixtureRepo, "com.fixture", "helper", "2.0.0", "");
        publishArtifact(fixtureRepo, "com.fixture", "new-transitive", "1.0.0", "");
        publishArtifact(fixtureRepo, "com.fixture", "win-only", "1.0.0", "");

        publishArtifact(fixtureRepo, "com.fixture", "target-lib", "1.0.0", """
                <dependencies>
                    <dependency>
                        <groupId>com.fixture</groupId>
                        <artifactId>helper</artifactId>
                        <version>1.0.0</version>
                    </dependency>
                </dependencies>
                """);

        // target-lib:2.0.0 -> helper:2.0.0 + new-transitive:1.0.0
        publishArtifact(fixtureRepo, "com.fixture", "target-lib", "2.0.0", """
                <dependencies>
                    <dependency>
                        <groupId>com.fixture</groupId>
                        <artifactId>helper</artifactId>
                        <version>2.0.0</version>
                    </dependency>
                    <dependency>
                        <groupId>com.fixture</groupId>
                        <artifactId>new-transitive</artifactId>
                        <version>1.0.0</version>
                    </dependency>
                </dependencies>
                """);

        resolverConfig = MavenResolverConfiguration.localFixtureRepositories(
                localRepo,
                List.of(new EffectiveRepository("fixture", fixtureRepo.toUri().toString(), "default", true, true))
        );

        MavenProfileDiscovery discovery = new MavenProfileDiscovery();
        MavenProfileActivationEvaluator evaluator = new MavenProfileActivationEvaluator();
        MavenBuildContextGenerator contextGenerator = new MavenBuildContextGenerator(evaluator);
        MavenEffectiveModelBuilder modelBuilder = new MavenEffectiveModelBuilder(discovery, evaluator);
        MavenDependencyGraphService graphService = new MavenDependencyGraphService(modelBuilder);

        analysisService = new UpgradeAnalysisService(
                discovery,
                contextGenerator,
                graphService,
                new MavenUpgradeApplier(),
                new DependencyGraphComparator(),
                new ImpactSignatureGenerator(),
                new ContextReductionService()
        );
    }

    @Test
    void shouldRunCompleteEndToEndUpgradeAnalysisAndReduceEquivalentContexts() throws Exception {
        String pom = """
                <project xmlns="http://maven.apache.org/POM/4.0.0">
                    <modelVersion>4.0.0</modelVersion>
                    <groupId>com.example</groupId>
                    <artifactId>vertical-slice-app</artifactId>
                    <version>1.0.0</version>
                    <profiles>
                        <profile>
                            <id>unix-transport</id>
                            <activation><os><family>unix</family></os></activation>
                            <dependencies>
                                <dependency>
                                    <groupId>com.fixture</groupId>
                                    <artifactId>target-lib</artifactId>
                                    <version>1.0.0</version>
                                </dependency>
                            </dependencies>
                        </profile>
                        <profile>
                            <id>windows-transport</id>
                            <activation><os><family>windows</family></os></activation>
                            <dependencies>
                                <dependency>
                                    <groupId>com.fixture</groupId>
                                    <artifactId>win-only</artifactId>
                                    <version>1.0.0</version>
                                </dependency>
                            </dependencies>
                        </profile>
                    </profiles>
                </project>
                """;

        BuildFileContent originalPom = new BuildFileContent(
                "pom.xml", "pom.xml", BuildTool.MAVEN, DependencyFileRole.ROOT_BUILD, pom
        );

        BuildContextGenerationRequest contextRequest = new BuildContextGenerationRequest(
                List.of(
                        new SupportedEnvironment("ctx-linux-jdk21", "21.0.8", "Linux", null, "amd64", "6.8.0",
                                Map.of(), Map.of(), Set.of(), Set.of(), "MATRIX"),
                        new SupportedEnvironment("ctx-mac-jdk21", "21.0.8", "Mac OS X", null, "aarch64", "14.5",
                                Map.of(), Map.of(), Set.of(), Set.of(), "MATRIX"),
                        new SupportedEnvironment("ctx-linux-jdk17", "17.0.12", "Linux", null, "amd64", "6.8.0",
                                Map.of(), Map.of(), Set.of(), Set.of(), "MATRIX"),
                        new SupportedEnvironment("ctx-win-jdk21", "21.0.8", "Windows 11", null, "amd64", "10.0",
                                Map.of(), Map.of(), Set.of(), Set.of(), "MATRIX")
                ),
                Set.of(), Set.of(), null
        );

        UpgradeProposal proposal = new UpgradeProposal("com.fixture", "target-lib", "1.0.0", "2.0.0");

        UpgradeAnalysisResult result = analysisService.analyze(
                List.of(originalPom),
                contextRequest,
                proposal,
                resolverConfig
        );

        // 1. Discovered 2 profiles and generated 4 explicit contexts.
        assertEquals(2, result.discoveredProfiles().size());
        assertEquals(4, result.contextGenerationResult().uniqueContextCount());

        // 2. All before/after resolutions succeeded cleanly.
        assertTrue(result.beforeGraphs().stream().allMatch(g -> g.status() == ResolutionStatus.SUCCESS));
        assertTrue(result.afterGraphs().stream().allMatch(g -> g.status() == ResolutionStatus.SUCCESS));

        // 3. Unix contexts show version upgrades (target-lib, helper) + added dep (new-transitive).
        ContextUpgradeComparisonResult linuxCmp = result.comparisons().stream()
                .filter(c -> "ctx-linux-jdk21".equals(c.contextId()))
                .findFirst().orElseThrow();
        assertTrue(linuxCmp.hasGraphChanges());
        assertFalse(linuxCmp.hasResolutionFailures());
        ModuleGraphComparison linuxMod = linuxCmp.moduleComparisons().get(0);
        assertEquals(1, linuxMod.addedDependencies().size());
        assertEquals("new-transitive", linuxMod.addedDependencies().get(0).artifactId());
        assertEquals(2, linuxMod.versionChanges().size());

        // 4. Windows context has no target-lib -> zero graph changes!
        ContextUpgradeComparisonResult winCmp = result.comparisons().stream()
                .filter(c -> "ctx-win-jdk21".equals(c.contextId()))
                .findFirst().orElseThrow();
        assertFalse(winCmp.hasGraphChanges());
        assertFalse(winCmp.hasResolutionFailures());

        // 5. Coverage-preserving context reduction: 4 -> 2 (50.0% reduction)!
        ContextReductionResult reduction = result.reductionResult();
        assertEquals(4, reduction.originalContextCount());
        assertEquals(2, reduction.distinctSignatureCount());
        assertEquals(2, reduction.groupCount());
        assertEquals(2, reduction.reductionCount());
        assertEquals(50.0, reduction.reductionPercentage());

        // First group: 3 unix contexts represented deterministically by ctx-linux-jdk17.
        assertEquals("ctx-linux-jdk17", reduction.groups().get(0).representativeContextId());
        assertEquals(
                List.of("ctx-linux-jdk17", "ctx-linux-jdk21", "ctx-mac-jdk21"),
                reduction.groups().get(0).memberContextIds()
        );
        // Second group: windows context.
        assertEquals("ctx-win-jdk21", reduction.groups().get(1).representativeContextId());
        assertEquals(List.of("ctx-win-jdk21"), reduction.groups().get(1).memberContextIds());

        // 6. Original POM content untouched.
        assertEquals(pom, originalPom.content());
    }

    private void publishArtifact(Path repo, String groupId, String artifactId, String version, String body) throws IOException {
        Path dir = repo.resolve(groupId.replace('.', '/')).resolve(artifactId).resolve(version);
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
        byte[] pomBytes = pom.getBytes(StandardCharsets.UTF_8);
        Files.write(dir.resolve(artifactId + "-" + version + ".pom"), pomBytes);
        Files.writeString(dir.resolve(artifactId + "-" + version + ".pom.sha1"), sha1(pomBytes));

        byte[] jarBytes = new byte[]{0x50, 0x4B, 0x05, 0x06};
        Files.write(dir.resolve(artifactId + "-" + version + ".jar"), jarBytes);
        Files.writeString(dir.resolve(artifactId + "-" + version + ".jar.sha1"), sha1(jarBytes));
    }

    private String sha1(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-1").digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
