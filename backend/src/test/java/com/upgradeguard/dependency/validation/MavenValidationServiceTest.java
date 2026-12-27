package com.upgradeguard.dependency.validation;

import com.upgradeguard.dependency.discovery.BuildFileContent;
import com.upgradeguard.dependency.discovery.BuildTool;
import com.upgradeguard.dependency.discovery.DependencyFileRole;
import com.upgradeguard.dependency.discovery.MavenBuildContext;
import com.upgradeguard.dependency.graph.ResolutionStatus;
import com.upgradeguard.dependency.reduction.ContextGroup;
import com.upgradeguard.dependency.reduction.ContextReductionResult;
import com.upgradeguard.dependency.signature.ImpactSignaturePayload;
import com.upgradeguard.dependency.upgrade.MavenUpgradeApplier;
import com.upgradeguard.dependency.upgrade.UpgradeProposal;
import com.upgradeguard.github.client.GitHubClient;
import com.upgradeguard.github.dto.RepositorySnapshot;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.*;

class MavenValidationServiceTest {

    @TempDir
    Path tempDir;

    private final MavenUpgradeApplier upgradeApplier = new MavenUpgradeApplier();

    private List<BuildFileContent> sampleBuildFiles() {
        String pom = """
                <project xmlns="http://maven.apache.org/POM/4.0.0">
                    <modelVersion>4.0.0</modelVersion>
                    <groupId>com.example</groupId>
                    <artifactId>val-demo</artifactId>
                    <version>1.0.0</version>
                    <dependencies>
                        <dependency>
                            <groupId>com.lib</groupId>
                            <artifactId>demo-lib</artifactId>
                            <version>1.0.0</version>
                        </dependency>
                    </dependencies>
                </project>
                """;
        return List.of(new BuildFileContent("pom.xml", "pom.xml", BuildTool.MAVEN, DependencyFileRole.ROOT_BUILD, pom));
    }

    private UpgradeProposal sampleProposal() {
        return new UpgradeProposal("com.lib", "demo-lib", "1.0.0", "2.0.0");
    }

    private ContextReductionResult twoGroupsForFourContexts() {
        ImpactSignaturePayload payload = new ImpactSignaturePayload(
                ResolutionStatus.SUCCESS, ResolutionStatus.SUCCESS, false,
                List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of()
        );
        return new ContextReductionResult(
                4, 2, 2, 2, 2, 50.0,
                List.of(
                        new ContextGroup("group-1", "hash-1", "ctx-1", "DETERMINISTIC_FIRST_CONTEXT_ID",
                                List.of("ctx-1", "ctx-2", "ctx-3"), 3,
                                ResolutionStatus.SUCCESS, ResolutionStatus.SUCCESS, payload, "scope"),
                        new ContextGroup("group-2", "hash-2", "ctx-4", "DETERMINISTIC_FIRST_CONTEXT_ID",
                                List.of("ctx-4"), 1,
                                ResolutionStatus.SUCCESS, ResolutionStatus.SUCCESS, payload, "scope")
                ),
                List.of()
        );
    }

    private MavenBuildContext ctx(String id, Set<String> activeProfiles, Map<String, String> userProps, Path projectDir) {
        return new MavenBuildContext(
                id, "21.0.8", "Linux", "unix", "amd64", "6.8.0",
                Map.of(), userProps, projectDir,
                activeProfiles, Set.of(), activeProfiles, Set.of(), "TEST"
        );
    }

    private Path createCompleteLocalProject(String dirName) throws IOException {
        Path projectDir = tempDir.resolve(dirName);
        Files.createDirectories(projectDir.resolve(".git"));
        Files.createDirectories(projectDir.resolve("src/main/java/com/example"));
        Files.createDirectories(projectDir.resolve("src/test/java/com/example"));
        Files.createDirectories(projectDir.resolve("src/main/resources"));
        Files.writeString(projectDir.resolve(".git/config"), "secret-git-config");
        Files.writeString(projectDir.resolve(".env"), "GITHUB_TOKEN=ghp_supersecret12345");
        Files.writeString(projectDir.resolve("pom.xml"), sampleBuildFiles().get(0).content());
        Files.writeString(projectDir.resolve("src/main/java/com/example/App.java"),
                "package com.example; public class App { public int add(int a, int b) { return a + b; } }");
        Files.writeString(projectDir.resolve("src/test/java/com/example/AppTest.java"),
                "package com.example; public class AppTest {}");
        Files.writeString(projectDir.resolve("src/main/resources/app.properties"), "name=demo");
        return projectDir;
    }

    private byte[] createMultiModuleGitHubZip(String topDirPrefix) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try (ZipOutputStream zos = new ZipOutputStream(baos)) {
            addZipEntry(zos, topDirPrefix + "pom.xml", "<project/>");
            addZipEntry(zos, topDirPrefix + "module-a/pom.xml", "<project/>");
            addZipEntry(zos, topDirPrefix + "module-a/src/main/java/com/example/Service.java",
                    "package com.example; public class Service {}");
            addZipEntry(zos, topDirPrefix + "module-a/src/main/resources/config.yml", "enabled: true");
            addZipEntry(zos, topDirPrefix + "module-b/pom.xml", "<project/>");
            addZipEntry(zos, topDirPrefix + "module-b/src/test/java/com/example/ServiceTest.java",
                    "package com.example; public class ServiceTest {}");
            addZipEntry(zos, topDirPrefix + ".git/HEAD", "ref: refs/heads/main");
            addZipEntry(zos, topDirPrefix + ".env", "SECRET=do-not-extract");
            addZipEntry(zos, topDirPrefix + "certs/private.pem", "PRIVATE KEY");
        }
        return baos.toByteArray();
    }

    private void addZipEntry(ZipOutputStream zos, String name, String content) throws IOException {
        zos.putNextEntry(new ZipEntry(name));
        zos.write(content.getBytes(StandardCharsets.UTF_8));
        zos.closeEntry();
    }

    @Test
    void shouldRejectArbitraryOrUnsupportedMavenGoals() {
        assertThrows(IllegalArgumentException.class, () -> ValidationGoal.fromString("clean deploy; rm -rf /"));
        assertThrows(IllegalArgumentException.class, () -> ValidationGoal.fromString("exec:java"));
        assertEquals(ValidationGoal.TEST, ValidationGoal.fromString(null));
        assertEquals(ValidationGoal.COMPILE, ValidationGoal.fromString("compile"));
    }

    @Test
    void shouldExtractCompleteMultiModuleSnapshotSafelyAndExcludeSecrets() throws Exception {
        Path extracted = tempDir.resolve("extracted-repo");
        byte[] zipBytes = createMultiModuleGitHubZip("example-demo-abc1234/");

        GitHubClient.extractZipSafely(new ByteArrayInputStream(zipBytes), extracted);

        assertTrue(Files.isRegularFile(extracted.resolve("pom.xml")));
        assertTrue(Files.isRegularFile(extracted.resolve("module-a/pom.xml")));
        assertTrue(Files.isRegularFile(extracted.resolve("module-a/src/main/java/com/example/Service.java")));
        assertTrue(Files.isRegularFile(extracted.resolve("module-a/src/main/resources/config.yml")));
        assertTrue(Files.isRegularFile(extracted.resolve("module-b/pom.xml")));
        assertTrue(Files.isRegularFile(extracted.resolve("module-b/src/test/java/com/example/ServiceTest.java")));

        assertFalse(Files.exists(extracted.resolve(".git")));
        assertFalse(Files.exists(extracted.resolve(".env")));
        assertFalse(Files.exists(extracted.resolve("certs/private.pem")));
    }

    @Test
    void shouldBlockZipSlipEntriesDuringSnapshotExtraction() throws Exception {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try (ZipOutputStream zos = new ZipOutputStream(baos)) {
            addZipEntry(zos, "owner-repo-sha/../../evil.txt", "pwned");
        }
        Path extracted = tempDir.resolve("zipslip-target");
        assertThrows(IOException.class,
                () -> GitHubClient.extractZipSafely(new ByteArrayInputStream(baos.toByteArray()), extracted));
    }

    @Test
    void shouldMaterializePinnedCommitSnapshotAndPreserveMultiModuleSourcesForDockerValidation() throws Exception {
        String parentPom = """
                <project xmlns="http://maven.apache.org/POM/4.0.0">
                    <modelVersion>4.0.0</modelVersion>
                    <groupId>com.example</groupId>
                    <artifactId>parent</artifactId>
                    <version>1.0.0</version>
                    <packaging>pom</packaging>
                    <modules>
                        <module>module-a</module>
                        <module>module-b</module>
                    </modules>
                </project>
                """;
        String moduleAPom = """
                <project xmlns="http://maven.apache.org/POM/4.0.0">
                    <modelVersion>4.0.0</modelVersion>
                    <parent><groupId>com.example</groupId><artifactId>parent</artifactId><version>1.0.0</version></parent>
                    <artifactId>module-a</artifactId>
                    <dependencies>
                        <dependency><groupId>com.lib</groupId><artifactId>demo-lib</artifactId><version>1.0.0</version></dependency>
                    </dependencies>
                </project>
                """;
        String moduleBPom = """
                <project xmlns="http://maven.apache.org/POM/4.0.0">
                    <modelVersion>4.0.0</modelVersion>
                    <parent><groupId>com.example</groupId><artifactId>parent</artifactId><version>1.0.0</version></parent>
                    <artifactId>module-b</artifactId>
                </project>
                """;
        List<BuildFileContent> buildFiles = List.of(
                new BuildFileContent("pom.xml", "pom.xml", BuildTool.MAVEN, DependencyFileRole.ROOT_BUILD, parentPom),
                new BuildFileContent("pom.xml", "module-a/pom.xml", BuildTool.MAVEN, DependencyFileRole.MODULE_BUILD, moduleAPom),
                new BuildFileContent("pom.xml", "module-b/pom.xml", BuildTool.MAVEN, DependencyFileRole.MODULE_BUILD, moduleBPom)
        );

        RepositorySnapshot pinnedSnapshot = new RepositorySnapshot(
                "example", "demo", "main", "deadbeef1234567890", "tree999"
        );
        byte[] zipBytes = createMultiModuleGitHubZip("example-demo-deadbee/");
        List<String> requestedShas = new ArrayList<>();

        DockerCommandExecutor executor = new DockerCommandExecutor() {
            @Override
            public boolean isDockerAvailable() {
                return true;
            }

            @Override
            public DockerExecutionOutput run(String containerName, List<String> dockerArgs, int timeoutSeconds) {
                for (int i = 0; i < dockerArgs.size(); i++) {
                    if ("-v".equals(dockerArgs.get(i)) && i + 1 < dockerArgs.size()) {
                        String mount = dockerArgs.get(i + 1);
                        Path ws = Path.of(mount.substring(0, mount.indexOf(":/workspace")));
                        assertTrue(Files.isRegularFile(ws.resolve("module-a/src/main/java/com/example/Service.java")));
                        assertTrue(Files.isRegularFile(ws.resolve("module-b/src/test/java/com/example/ServiceTest.java")));
                        assertFalse(Files.exists(ws.resolve(".git")));
                        assertFalse(Files.exists(ws.resolve(".env")));
                        try {
                            assertTrue(Files.readString(ws.resolve("module-a/pom.xml")).contains("<version>2.0.0</version>"));
                        } catch (IOException e) {
                            fail(e);
                        }
                    }
                }
                return new DockerExecutionOutput(0, false, "Tests run: 1, Failures: 0", "");
            }
        };

        MavenValidationService service = new MavenValidationService(
                executor, upgradeApplier, true, true, "1024m", "1.0"
        );

        MavenValidationService.SnapshotMaterializer materializer = (snapshot, targetDir) -> {
            requestedShas.add(snapshot.commitSha());
            GitHubClient.extractZipSafely(new ByteArrayInputStream(zipBytes), targetDir);
            return targetDir;
        };

        List<RepresentativeValidationResult> results = service.validateRepresentatives(
                buildFiles,
                List.of(ctx("ctx-1", Set.of(), Map.of(), null), ctx("ctx-4", Set.of(), Map.of(), null)),
                sampleProposal(),
                twoGroupsForFourContexts(),
                List.of(),
                ValidationPolicy.defaultPolicy(),
                pinnedSnapshot,
                materializer
        );

        assertEquals(List.of("deadbeef1234567890", "deadbeef1234567890"), requestedShas);
        assertTrue(results.stream().allMatch(r ->
                r.validationStatus() == ValidationStatus.ACTUAL
                        && r.buildOutcome() == ValidationBuildOutcome.SUCCESS
                        && r.reason().contains("deadbeef1234567890")));
    }

    @Test
    void shouldRejectPomOnlyOrIncompleteSourceSnapshotWithNotPerformed() throws Exception {
        Path pomOnlyDir = tempDir.resolve("pom-only-repo");
        Files.createDirectories(pomOnlyDir);
        Files.writeString(pomOnlyDir.resolve("pom.xml"), sampleBuildFiles().get(0).content());

        DockerCommandExecutor executor = new DockerCommandExecutor() {
            @Override
            public boolean isDockerAvailable() {
                return true;
            }

            @Override
            public DockerExecutionOutput run(String containerName, List<String> dockerArgs, int timeoutSeconds) {
                throw new AssertionError("Docker must NOT run on incomplete POM-only snapshot for compile/test");
            }
        };

        MavenValidationService service = new MavenValidationService(
                executor, upgradeApplier, true, true, "1024m", "1.0"
        );

        List<RepresentativeValidationResult> results = service.validateRepresentatives(
                sampleBuildFiles(),
                List.of(ctx("ctx-1", Set.of(), Map.of(), pomOnlyDir), ctx("ctx-4", Set.of(), Map.of(), null)),
                sampleProposal(),
                twoGroupsForFourContexts(),
                List.of(),
                ValidationPolicy.defaultPolicy()
        );

        assertEquals(ValidationStatus.NOT_PERFORMED, results.get(0).validationStatus());
        assertEquals(ValidationBuildOutcome.NOT_APPLICABLE, results.get(0).buildOutcome());
        assertTrue(results.get(0).reason().contains("Incomplete repository snapshot"));

        assertEquals(ValidationStatus.NOT_PERFORMED, results.get(1).validationStatus());
        assertTrue(results.get(1).reason().contains("Complete repository source snapshot is unavailable"));
    }

    @Test
    void shouldReturnNotPerformedWhenSnapshotDownloadFails() {
        DockerCommandExecutor executor = new DockerCommandExecutor() {
            @Override
            public boolean isDockerAvailable() {
                return true;
            }

            @Override
            public DockerExecutionOutput run(String containerName, List<String> dockerArgs, int timeoutSeconds) {
                throw new AssertionError("Docker must not run if snapshot download failed");
            }
        };

        MavenValidationService service = new MavenValidationService(
                executor, upgradeApplier, true, true, "1024m", "1.0"
        );

        RepositorySnapshot snapshot = new RepositorySnapshot("example", "demo", "main", "abc123", "tree1");
        MavenValidationService.SnapshotMaterializer failingMaterializer = (snap, dir) -> {
            throw new IOException("GitHub archive download failed with HTTP 502");
        };

        List<RepresentativeValidationResult> results = service.validateRepresentatives(
                sampleBuildFiles(),
                List.of(ctx("ctx-1", Set.of(), Map.of(), null), ctx("ctx-4", Set.of(), Map.of(), null)),
                sampleProposal(),
                twoGroupsForFourContexts(),
                List.of(),
                ValidationPolicy.defaultPolicy(),
                snapshot,
                failingMaterializer
        );

        assertTrue(results.stream().allMatch(r ->
                r.validationStatus() == ValidationStatus.NOT_PERFORMED
                        && r.reason().contains("HTTP 502")));
    }

    @Test
    void shouldReturnActualSuccessForRepresentativesAndCleanUpWorkspace() throws Exception {
        Path projectDir = createCompleteLocalProject("repo-complete");

        List<Path> observedWorkspaces = new ArrayList<>();

        DockerCommandExecutor executor = new DockerCommandExecutor() {
            @Override
            public boolean isDockerAvailable() {
                return true;
            }

            @Override
            public DockerExecutionOutput run(String containerName, List<String> dockerArgs, int timeoutSeconds) {
                for (int i = 0; i < dockerArgs.size(); i++) {
                    if ("-v".equals(dockerArgs.get(i)) && i + 1 < dockerArgs.size()) {
                        String mount = dockerArgs.get(i + 1);
                        Path workspace = Path.of(mount.substring(0, mount.indexOf(":/workspace")));
                        observedWorkspaces.add(workspace);
                        assertFalse(Files.exists(workspace.resolve(".git")));
                        assertFalse(Files.exists(workspace.resolve(".env")));
                        assertTrue(Files.isRegularFile(workspace.resolve("src/main/java/com/example/App.java")));
                        try {
                            String pomContent = Files.readString(workspace.resolve("pom.xml"));
                            assertTrue(pomContent.contains("<version>2.0.0</version>"));
                        } catch (Exception e) {
                            fail(e);
                        }
                    }
                }
                return new DockerExecutionOutput(0, false, "BUILD SUCCESS with ghp_leakedtoken999", "");
            }
        };

        MavenValidationService service = new MavenValidationService(
                executor, upgradeApplier, true, true, "1024m", "1.0"
        );

        List<MavenBuildContext> contexts = List.of(
                ctx("ctx-1", Set.of("prod"), Map.of("skipTests", "false"), projectDir),
                ctx("ctx-2", Set.of("prod"), Map.of(), projectDir),
                ctx("ctx-3", Set.of("prod"), Map.of(), projectDir),
                ctx("ctx-4", Set.of("dev"), Map.of(), projectDir)
        );

        List<RepresentativeValidationResult> results = service.validateRepresentatives(
                sampleBuildFiles(),
                contexts,
                sampleProposal(),
                twoGroupsForFourContexts(),
                List.of(),
                ValidationPolicy.defaultPolicy()
        );

        assertEquals(2, results.size());
        for (RepresentativeValidationResult res : results) {
            assertEquals(ValidationStatus.ACTUAL, res.validationStatus());
            assertEquals(ValidationBuildOutcome.SUCCESS, res.buildOutcome());
            assertEquals(0, res.exitCode());
            assertFalse(res.timedOut());
            assertTrue(res.command().contains("--network=none"));
            assertTrue(res.command().contains("--cap-drop=ALL"));
            assertFalse(res.stdout().contains("ghp_leakedtoken999"));
            assertTrue(res.stdout().contains("ghp_***"));
        }

        assertEquals(2, observedWorkspaces.size());
        for (Path ws : observedWorkspaces) {
            assertFalse(Files.exists(ws));
        }
    }

    @Test
    void shouldReportActualCompileAndTestFailureAndTimeoutAndCleanUpWorkspace() throws Exception {
        Path projectDir = createCompleteLocalProject("repo-failures");
        List<Path> observedWorkspaces = new ArrayList<>();
        DockerCommandExecutor executor = new DockerCommandExecutor() {
            int call = 0;

            @Override
            public boolean isDockerAvailable() {
                return true;
            }

            @Override
            public DockerExecutionOutput run(String containerName, List<String> dockerArgs, int timeoutSeconds) {
                for (int i = 0; i < dockerArgs.size(); i++) {
                    if ("-v".equals(dockerArgs.get(i)) && i + 1 < dockerArgs.size()) {
                        String mount = dockerArgs.get(i + 1);
                        observedWorkspaces.add(Path.of(mount.substring(0, mount.indexOf(":/workspace"))));
                    }
                }
                call++;
                if (call == 1) {
                    return new DockerExecutionOutput(1, false, "", "COMPILATION ERROR");
                }
                return new DockerExecutionOutput(-1, true, "", "Timed out");
            }
        };

        MavenValidationService service = new MavenValidationService(
                executor, upgradeApplier, true, true, "1024m", "1.0"
        );

        ValidationPolicy compilePolicy = service.buildPolicy(ValidationGoal.COMPILE, 60, false, true);
        List<RepresentativeValidationResult> results = service.validateRepresentatives(
                sampleBuildFiles(),
                List.of(
                        ctx("ctx-1", Set.of(), Map.of(), projectDir),
                        ctx("ctx-4", Set.of(), Map.of(), projectDir)
                ),
                sampleProposal(),
                twoGroupsForFourContexts(),
                List.of(),
                compilePolicy
        );

        assertEquals(ValidationStatus.ACTUAL, results.get(0).validationStatus());
        assertEquals(ValidationBuildOutcome.FAILURE, results.get(0).buildOutcome());
        assertEquals("compile", results.get(0).goal());
        assertEquals(1, results.get(0).exitCode());

        assertEquals(ValidationStatus.ACTUAL, results.get(1).validationStatus());
        assertEquals(ValidationBuildOutcome.TIMEOUT, results.get(1).buildOutcome());
        assertTrue(results.get(1).timedOut());

        for (Path ws : observedWorkspaces) {
            assertFalse(Files.exists(ws));
        }
    }

    @Test
    void shouldReturnNotPerformedWhenDockerUnavailableOrDisabledAndSimulatedOnlyWhenExplicitlyRequested() {
        DockerCommandExecutor unavailableDocker = new DockerCommandExecutor() {
            @Override
            public boolean isDockerAvailable() {
                return false;
            }

            @Override
            public DockerExecutionOutput run(String containerName, List<String> dockerArgs, int timeoutSeconds) {
                throw new AssertionError("Should not invoke docker when unavailable");
            }
        };

        MavenValidationService service = new MavenValidationService(
                unavailableDocker, upgradeApplier, true, true, "1024m", "1.0"
        );

        List<MavenBuildContext> contexts = List.of(
                ctx("ctx-1", Set.of(), Map.of(), null),
                ctx("ctx-4", Set.of(), Map.of(), null)
        );

        List<RepresentativeValidationResult> notPerformed = service.validateRepresentatives(
                sampleBuildFiles(), contexts, sampleProposal(), twoGroupsForFourContexts(),
                List.of(), ValidationPolicy.defaultPolicy()
        );
        assertTrue(notPerformed.stream().allMatch(r ->
                r.validationStatus() == ValidationStatus.NOT_PERFORMED
                        && r.buildOutcome() == ValidationBuildOutcome.NOT_APPLICABLE
                        && r.reason().contains("Docker daemon is unavailable")));

        ValidationPolicy simPolicy = service.buildPolicy(ValidationGoal.TEST, 60, true, true);
        List<RepresentativeValidationResult> simulated = service.validateRepresentatives(
                sampleBuildFiles(), contexts, sampleProposal(), twoGroupsForFourContexts(),
                List.of(), simPolicy
        );
        assertTrue(simulated.stream().allMatch(r ->
                r.validationStatus() == ValidationStatus.SIMULATED
                        && r.buildOutcome() == ValidationBuildOutcome.NOT_APPLICABLE
                        && r.reason().contains("SIMULATED")));

        MavenValidationService disabledService = new MavenValidationService(
                unavailableDocker, upgradeApplier, false, true, "1024m", "1.0"
        );
        List<RepresentativeValidationResult> disabled = disabledService.validateRepresentatives(
                sampleBuildFiles(), contexts, sampleProposal(), twoGroupsForFourContexts(),
                List.of(), disabledService.buildPolicy(ValidationGoal.TEST, 60, true, true)
        );
        assertTrue(disabled.stream().allMatch(r ->
                r.validationStatus() == ValidationStatus.NOT_PERFORMED
                        && r.reason().contains("disabled")));
    }

    @Test
    void shouldRejectUnsafeProfileOrPropertyInjectionWithoutRunningDocker() {
        DockerCommandExecutor executor = new DockerCommandExecutor() {
            @Override
            public boolean isDockerAvailable() {
                return true;
            }

            @Override
            public DockerExecutionOutput run(String containerName, List<String> dockerArgs, int timeoutSeconds) {
                throw new AssertionError("Unsafe parameters must be rejected before Docker runs");
            }
        };

        MavenValidationService service = new MavenValidationService(
                executor, upgradeApplier, true, true, "1024m", "1.0"
        );

        List<RepresentativeValidationResult> results = service.validateRepresentatives(
                sampleBuildFiles(),
                List.of(
                        ctx("ctx-1", Set.of("bad;rm -rf /"), Map.of(), null),
                        ctx("ctx-4", Set.of(), Map.of("key", "$(whoami)"), null)
                ),
                sampleProposal(),
                twoGroupsForFourContexts(),
                List.of(),
                ValidationPolicy.defaultPolicy()
        );

        assertTrue(results.stream().allMatch(r ->
                r.validationStatus() == ValidationStatus.NOT_PERFORMED
                        && r.reason().contains("Unsafe characters")));
    }

    @Test
    void shouldDefaultTimeoutTo600SecondsAndSupportCustomAndUnlimitedModes() {
        assertEquals(600, ValidationPolicy.defaultPolicy().timeoutSeconds());
        assertFalse(ValidationPolicy.defaultPolicy().unlimitedTimeout());

        DockerCommandExecutor executor = new DockerCommandExecutor() {
            @Override
            public boolean isDockerAvailable() {
                return false;
            }
        };
        MavenValidationService service = new MavenValidationService(
                executor, upgradeApplier, true, true, "1024m", "1.0"
        );

        ValidationPolicy defaultFromNull = service.buildPolicy(ValidationGoal.TEST, null, false, true);
        assertEquals(600, defaultFromNull.timeoutSeconds());
        assertFalse(defaultFromNull.unlimitedTimeout());

        ValidationPolicy customLong = service.buildPolicy(ValidationGoal.TEST, 1200, false, false, true);
        assertEquals(1200, customLong.timeoutSeconds());
        assertFalse(customLong.unlimitedTimeout());

        ValidationPolicy unlimited = service.buildPolicy(ValidationGoal.TEST, 120, true, false, true);
        assertNull(unlimited.timeoutSeconds());
        assertTrue(unlimited.unlimitedTimeout());

        assertThrows(IllegalArgumentException.class,
                () -> service.buildPolicy(ValidationGoal.TEST, 0, false, false, true));
        assertThrows(IllegalArgumentException.class,
                () -> service.buildPolicy(ValidationGoal.TEST, -30, false, false, true));
    }

    @Test
    void shouldPassUnlimitedTimeoutToExecutorAsNull() throws Exception {
        Path projectDir = createCompleteLocalProject("repo-unlimited");
        List<Integer> observedTimeouts = new ArrayList<>();

        DockerCommandExecutor executor = new DockerCommandExecutor() {
            @Override
            public boolean isDockerAvailable() {
                return true;
            }

            @Override
            public DockerExecutionOutput run(
                    String containerName,
                    List<String> dockerArgs,
                    Integer timeoutSeconds,
                    ValidationCancellationToken token
            ) {
                observedTimeouts.add(timeoutSeconds);
                return new DockerExecutionOutput(0, false, false, "BUILD SUCCESS", "");
            }
        };

        MavenValidationService service = new MavenValidationService(
                executor, upgradeApplier, true, true, "1024m", "1.0"
        );
        ValidationPolicy unlimited = service.buildPolicy(ValidationGoal.COMPILE, null, true, false, true);

        List<RepresentativeValidationResult> results = service.validateRepresentatives(
                sampleBuildFiles(),
                List.of(ctx("ctx-1", Set.of(), Map.of(), projectDir), ctx("ctx-4", Set.of(), Map.of(), projectDir)),
                sampleProposal(),
                twoGroupsForFourContexts(),
                List.of(),
                unlimited,
                null,
                null,
                new ValidationCancellationToken(),
                null
        );

        assertEquals(2, observedTimeouts.size());
        assertNull(observedTimeouts.get(0));
        assertNull(observedTimeouts.get(1));
        assertTrue(results.stream().allMatch(r -> r.buildOutcome() == ValidationBuildOutcome.SUCCESS));
    }

    @Test
    void shouldCancelRunningValidationPreserveLogsAndSkipPendingContexts() throws Exception {
        Path projectDir = createCompleteLocalProject("repo-cancel");
        List<String> startedContainers = new ArrayList<>();
        List<String> removedContainers = new ArrayList<>();
        List<RepresentativeValidationResult> partialResults = new ArrayList<>();

        ValidationCancellationToken token = new ValidationCancellationToken(removedContainers::add);

        DockerCommandExecutor executor = new DockerCommandExecutor() {
            @Override
            public boolean isDockerAvailable() {
                return true;
            }

            @Override
            public DockerExecutionOutput run(
                    String containerName,
                    List<String> dockerArgs,
                    Integer timeoutSeconds,
                    ValidationCancellationToken cancellationToken
            ) {
                startedContainers.add(containerName);
                cancellationToken.register(containerName, null);
                cancellationToken.cancel();
                return new DockerExecutionOutput(-1, false, true, "partial stdout line", "partial stderr line");
            }
        };

        MavenValidationService service = new MavenValidationService(
                executor, upgradeApplier, true, true, "1024m", "1.0"
        );

        List<RepresentativeValidationResult> results = service.validateRepresentatives(
                sampleBuildFiles(),
                List.of(ctx("ctx-1", Set.of(), Map.of(), projectDir), ctx("ctx-4", Set.of(), Map.of(), projectDir)),
                sampleProposal(),
                twoGroupsForFourContexts(),
                List.of(),
                ValidationPolicy.defaultPolicy(),
                null,
                null,
                token,
                partialResults::add
        );

        // Only the first container should have started; the second context must be skipped.
        assertEquals(1, startedContainers.size());
        assertEquals(startedContainers, removedContainers);
        assertEquals(2, results.size());
        assertEquals(2, partialResults.size());

        assertEquals(ValidationBuildOutcome.CANCELLED, results.get(0).buildOutcome());
        assertEquals("partial stdout line", results.get(0).stdout());
        assertEquals("partial stderr line", results.get(0).stderr());
        assertEquals(ValidationBuildOutcome.CANCELLED, results.get(1).buildOutcome());
        assertTrue(results.get(1).reason().contains("cancelled before this context started"));
    }

    @Test
    void shouldHandleIdempotentMultiContainerCancellation() {
        List<String> removed = new ArrayList<>();
        ValidationCancellationToken token = new ValidationCancellationToken(removed::add);

        token.register("container-a", null);
        token.register("container-b", null);
        assertEquals(2, token.activeCount());

        assertTrue(token.cancel());
        assertFalse(token.cancel());
        assertTrue(token.isCancelled());
        assertEquals(0, token.activeCount());
        assertTrue(removed.containsAll(List.of("container-a", "container-b")));

        // Registering after cancel immediately cleans up the late container.
        token.register("container-late", null);
        assertTrue(removed.contains("container-late"));
        assertEquals(0, token.activeCount());
    }

    @Test
    void shouldPreserveHeadAndTailWhenMavenLogExceedsBufferAndEmitLiveLines() throws Exception {
        String header = "[INFO] Scanning for projects...\n";
        String middle = "x".repeat(500) + "\n";
        String footer = "[INFO] Tests run: 420, Failures: 0, Errors: 0\n[INFO] BUILD SUCCESS\n";
        byte[] fullBytes = (header + middle + footer).getBytes(StandardCharsets.UTF_8);

        List<String> observedLines = new ArrayList<>();
        int[] activityCount = {0};

        DockerCommandExecutor.ExecutionListener listener = new DockerCommandExecutor.ExecutionListener() {
            @Override
            public void onLogLine(String line) {
                observedLines.add(line);
            }

            @Override
            public void onActivity() {
                activityCount[0]++;
            }
        };

        ProcessDockerCommandExecutor.StreamCollector collector =
                new ProcessDockerCommandExecutor.StreamCollector(
                        new ByteArrayInputStream(fullBytes),
                        listener,
                        40,
                        120
                );
        collector.run();

        String captured = collector.content();
        assertTrue(captured.contains("[INFO] Scanning for projects..."));
        assertTrue(captured.contains("[middle output truncated; showing head and tail]"));
        assertTrue(captured.contains("[INFO] Tests run: 420, Failures: 0, Errors: 0"));
        assertTrue(captured.contains("[INFO] BUILD SUCCESS"));
        assertTrue(activityCount[0] > 0);
        assertTrue(observedLines.contains("[INFO] BUILD SUCCESS"));
    }

    @Test
    void shouldDetectMavenExecutionStagesAndEmitStageTransitions() throws Exception {
        assertEquals(
                ValidationExecutionStage.DEPENDENCY_RESOLUTION,
                MavenStageDetector.detectFromLine("Downloading from central: https://repo.maven.apache.org/...", ValidationExecutionStage.DOCKER_STARTING)
        );
        assertEquals(
                ValidationExecutionStage.COMPILING,
                MavenStageDetector.detectFromLine("[INFO] Compiling 264 source files with javac", ValidationExecutionStage.DEPENDENCY_RESOLUTION)
        );
        assertEquals(
                ValidationExecutionStage.RUNNING_TESTS,
                MavenStageDetector.detectFromLine("[INFO] Running org.apache.commons.lang3.StringUtilsTest", ValidationExecutionStage.COMPILING)
        );

        Path projectDir = createCompleteLocalProject("repo-stages");
        List<ValidationExecutionStage> stages = new ArrayList<>();
        DockerCommandExecutor executor = new DockerCommandExecutor() {
            @Override
            public boolean isDockerAvailable() {
                return true;
            }

            @Override
            public DockerExecutionOutput run(
                    String containerName,
                    List<String> dockerArgs,
                    Integer timeoutSeconds,
                    ValidationCancellationToken token,
                    ExecutionListener listener
            ) {
                if (listener != null) {
                    listener.onLogLine("[INFO] Compiling 10 source files");
                    listener.onLogLine("[INFO] BUILD SUCCESS");
                }
                return new DockerExecutionOutput(0, false, false, "[INFO] BUILD SUCCESS", "");
            }
        };

        MavenValidationService service = new MavenValidationService(
                executor, upgradeApplier, true, true, "1024m", "1.0"
        );
        List<RepresentativeValidationResult> results = service.validateRepresentatives(
                sampleBuildFiles(),
                List.of(ctx("ctx-1", Set.of(), Map.of(), projectDir)),
                sampleProposal(),
                new ContextReductionResult(
                        1, 1, 1, 1, 0, 0.0,
                        List.of(new ContextGroup("group-1", "hash-1", "ctx-1", "DETERMINISTIC_FIRST_CONTEXT_ID",
                                List.of("ctx-1"), 1, ResolutionStatus.SUCCESS, ResolutionStatus.SUCCESS,
                                new ImpactSignaturePayload(ResolutionStatus.SUCCESS, ResolutionStatus.SUCCESS, false,
                                        List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of()),
                                "scope")),
                        List.of()
                ),
                List.of(),
                ValidationPolicy.defaultPolicy(),
                null,
                null,
                new ValidationCancellationToken(),
                null,
                stages::add,
                null,
                null
        );

        assertEquals(ValidationBuildOutcome.SUCCESS, results.get(0).buildOutcome());
        assertEquals(
                List.of(
                        ValidationExecutionStage.PREPARING,
                        ValidationExecutionStage.SOURCE_PREPARATION,
                        ValidationExecutionStage.DOCKER_STARTING,
                        ValidationExecutionStage.COLLECTING_RESULTS,
                        ValidationExecutionStage.COMPLETED
                ),
                stages
        );
    }

    @Test
    void shouldClassifyResourceExhaustionSeparatelyFromBuildFailures() {
        assertTrue(MavenValidationService.isResourceExhaustion(137, "", ""));
        assertTrue(MavenValidationService.isResourceExhaustion(1, "Caused by: java.lang.OutOfMemoryError: Java heap space", ""));
        assertTrue(MavenValidationService.isResourceExhaustion(1, "", "GC overhead limit exceeded"));
        assertTrue(MavenValidationService.isResourceExhaustion(1, "java.lang.OutOfMemoryError: Metaspace", ""));
        assertTrue(MavenValidationService.isResourceExhaustion(1, "", "unable to create native thread"));
        assertTrue(MavenValidationService.isResourceExhaustion(1, "", "Cannot allocate memory"));

        // Ordinary failures and unrelated Surefire messages must NOT be classified as OOM.
        assertFalse(MavenValidationService.isResourceExhaustion(1, "COMPILATION ERROR: incompatible types", ""));
        assertFalse(MavenValidationService.isResourceExhaustion(1, "Tests run: 10, Failures: 1, Errors: 0", ""));
        assertFalse(MavenValidationService.isResourceExhaustion(1,
                "Surefire is going to kill self fork JVM. Maven did not acknowledge the end of the fork (BYE_ACK) within 30 seconds.",
                ""));
    }

    @Test
    void shouldEnforceBoundedMemoryLimitsAndPassHeapFlagsToDockerAndMaven() throws Exception {
        ValidationPolicy defaults = ValidationPolicy.defaultPolicy();
        assertEquals("3072m", defaults.memoryLimit());
        assertEquals("2.0", defaults.cpuLimit());
        assertEquals(1024, defaults.mavenHeapMb());
        assertEquals(1024, defaults.surefireForkHeapMb());

        // Reject container limits below 256m or heap sums exceeding the container limit.
        assertThrows(IllegalArgumentException.class,
                () -> new ValidationPolicy(true, true, false, ValidationGoal.TEST, 600, "128m", "1.0", true, 128, 128));
        assertThrows(IllegalArgumentException.class,
                () -> new ValidationPolicy(true, true, false, ValidationGoal.TEST, 600, "2048m", "2.0", true, 1200, 1200));
        assertThrows(IllegalArgumentException.class,
                () -> new ValidationPolicy(true, true, false, ValidationGoal.TEST, 600, "2048m", "2.0", true, 64, 512));
        assertThrows(IllegalArgumentException.class,
                () -> new ValidationPolicy(true, true, false, ValidationGoal.TEST, 600, "2048m", "2.0", true, 512, 64));

        Path projectDir = createCompleteLocalProject("repo-memory-flags");
        List<String> capturedArgs = new ArrayList<>();
        DockerCommandExecutor executor = new DockerCommandExecutor() {
            @Override
            public boolean isDockerAvailable() {
                return true;
            }

            @Override
            public DockerExecutionOutput run(
                    String containerName,
                    List<String> dockerArgs,
                    Integer timeoutSeconds,
                    ValidationCancellationToken token,
                    ExecutionListener listener
            ) {
                capturedArgs.addAll(dockerArgs);
                return new DockerExecutionOutput(0, false, false, "BUILD SUCCESS", "");
            }
        };

        MavenValidationService service = new MavenValidationService(
                executor, upgradeApplier, true, true, "3072m", "2.0"
        );
        ValidationPolicy customPolicy = service.buildPolicy(
                ValidationGoal.TEST, 600, false, false, true, "4096m", "2.0", 1536, 1536
        );
        List<RepresentativeValidationResult> results = service.validateRepresentatives(
                sampleBuildFiles(),
                List.of(ctx("ctx-1", Set.of(), Map.of(), projectDir)),
                sampleProposal(),
                new ContextReductionResult(
                        1, 1, 1, 1, 0, 0.0,
                        List.of(new ContextGroup("group-1", "hash-1", "ctx-1", "DETERMINISTIC_FIRST_CONTEXT_ID",
                                List.of("ctx-1"), 1, ResolutionStatus.SUCCESS, ResolutionStatus.SUCCESS,
                                new ImpactSignaturePayload(ResolutionStatus.SUCCESS, ResolutionStatus.SUCCESS, false,
                                        List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of()),
                                "scope")),
                        List.of()
                ),
                List.of(),
                customPolicy
        );

        assertEquals(ValidationBuildOutcome.SUCCESS, results.get(0).buildOutcome());
        assertTrue(capturedArgs.contains("--memory=4096m"));
        assertTrue(capturedArgs.contains("--cpus=2.0"));
        assertTrue(capturedArgs.contains("/root/.m2:rw,nosuid,size=1024m"));
        assertTrue(capturedArgs.contains("MAVEN_OPTS=-Xmx1536m"));
        assertTrue(capturedArgs.contains("-DargLine=-Xmx1536m"));
    }

    @Test
    void shouldReportResourceExhaustedOutcomeWhenContainerHitsOutOfMemory() throws Exception {
        Path projectDir = createCompleteLocalProject("repo-oom");
        DockerCommandExecutor executor = new DockerCommandExecutor() {
            @Override
            public boolean isDockerAvailable() {
                return true;
            }

            @Override
            public DockerExecutionOutput run(
                    String containerName,
                    List<String> dockerArgs,
                    Integer timeoutSeconds,
                    ValidationCancellationToken token,
                    ExecutionListener listener
            ) {
                return new DockerExecutionOutput(
                        1,
                        false,
                        false,
                        "Surefire is going to kill self fork JVM. Maven did not acknowledge the end of the fork (BYE_ACK) within 30 seconds.\nJava heap space",
                        ""
                );
            }
        };

        MavenValidationService service = new MavenValidationService(
                executor, upgradeApplier, true, true, "3072m", "2.0"
        );
        List<RepresentativeValidationResult> results = service.validateRepresentatives(
                sampleBuildFiles(),
                List.of(ctx("ctx-1", Set.of(), Map.of(), projectDir)),
                sampleProposal(),
                new ContextReductionResult(
                        1, 1, 1, 1, 0, 0.0,
                        List.of(new ContextGroup("group-1", "hash-1", "ctx-1", "DETERMINISTIC_FIRST_CONTEXT_ID",
                                List.of("ctx-1"), 1, ResolutionStatus.SUCCESS, ResolutionStatus.SUCCESS,
                                new ImpactSignaturePayload(ResolutionStatus.SUCCESS, ResolutionStatus.SUCCESS, false,
                                        List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of()),
                                "scope")),
                        List.of()
                ),
                List.of(),
                ValidationPolicy.defaultPolicy()
        );

        assertEquals(ValidationStatus.ACTUAL, results.get(0).validationStatus());
        assertEquals(ValidationBuildOutcome.RESOURCE_EXHAUSTED, results.get(0).buildOutcome());
        assertTrue(results.get(0).reason().contains("resource exhaustion issue"));
        assertTrue(results.get(0).reason().contains("MAVEN_OPTS=-Xmx1024m"));
        assertTrue(results.get(0).reason().contains("surefire fork=-Xmx1024m"));
    }
}
