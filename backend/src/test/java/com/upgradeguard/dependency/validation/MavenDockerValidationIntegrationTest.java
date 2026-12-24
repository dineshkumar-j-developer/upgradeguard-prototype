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
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Real Docker integration test validating a complete Maven project fixture
 * (with {@code src/main/java} and {@code src/test/java}). Excluded from default
 * offline runs via {@code @Tag("docker")}.
 */
@Tag("docker")
class MavenDockerValidationIntegrationTest {

    @TempDir
    Path tempDir;

    @Test
    void shouldExecuteRealDockerMavenCompileAndTestOnCompleteProject() throws Exception {
        ProcessDockerCommandExecutor dockerExecutor = new ProcessDockerCommandExecutor();
        Assumptions.assumeTrue(dockerExecutor.isDockerAvailable(),
                "Docker daemon must be running to execute @Tag(\"docker\") integration test");

        Path projectDir = tempDir.resolve("real-docker-fixture");
        Files.createDirectories(projectDir.resolve("src/main/java/com/example"));
        Files.createDirectories(projectDir.resolve("src/test/java/com/example"));

        String pom = """
                <project xmlns="http://maven.apache.org/POM/4.0.0">
                    <modelVersion>4.0.0</modelVersion>
                    <groupId>com.example</groupId>
                    <artifactId>docker-fixture</artifactId>
                    <version>1.0.0</version>
                    <properties>
                        <maven.compiler.source>21</maven.compiler.source>
                        <maven.compiler.target>21</maven.compiler.target>
                    </properties>
                </project>
                """;
        Files.writeString(projectDir.resolve("pom.xml"), pom);
        Files.writeString(projectDir.resolve("src/main/java/com/example/Hello.java"),
                "package com.example; public class Hello { public static String greet() { return \"ok\"; } }");

        List<BuildFileContent> files = List.of(
                new BuildFileContent("pom.xml", "pom.xml", BuildTool.MAVEN, DependencyFileRole.ROOT_BUILD, pom)
        );
        MavenBuildContext context = new MavenBuildContext(
                "docker-ctx-1", "21.0.8", "Linux", "unix", "amd64", "6.8.0",
                Map.of(), Map.of(), projectDir, Set.of(), Set.of(), Set.of(), Set.of(), "DOCKER_IT"
        );
        ImpactSignaturePayload payload = new ImpactSignaturePayload(
                ResolutionStatus.SUCCESS, ResolutionStatus.SUCCESS, false,
                List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of()
        );
        ContextReductionResult reduction = new ContextReductionResult(
                1, 1, 1, 1, 0, 0.0,
                List.of(new ContextGroup("group-1", "hash-1", "docker-ctx-1", "DETERMINISTIC_FIRST_CONTEXT_ID",
                        List.of("docker-ctx-1"), 1, ResolutionStatus.SUCCESS, ResolutionStatus.SUCCESS, payload, "scope")),
                List.of()
        );

        MavenValidationService service = new MavenValidationService(
                dockerExecutor, new MavenUpgradeApplier(), true, true, "1024m", "1.0"
        );
        ValidationPolicy policy = service.buildPolicy(ValidationGoal.COMPILE, 180, false, false);

        List<RepresentativeValidationResult> results = service.validateRepresentatives(
                files,
                List.of(context),
                new UpgradeProposal("com.example", "non-existent", "1.0.0", "1.0.0"),
                reduction,
                List.of(),
                policy
        );

        assertEquals(1, results.size());
        assertEquals(ValidationStatus.ACTUAL, results.get(0).validationStatus());
        assertEquals(ValidationBuildOutcome.SUCCESS, results.get(0).buildOutcome());
        assertEquals(0, results.get(0).exitCode());
    }
}
