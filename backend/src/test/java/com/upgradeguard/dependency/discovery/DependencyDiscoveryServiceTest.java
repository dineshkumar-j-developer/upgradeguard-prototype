package com.upgradeguard.dependency.discovery;

import com.upgradeguard.dependency.gradle.GradleDependencyParser;
import com.upgradeguard.github.dto.GitHubTreeItemResponse;
import com.upgradeguard.github.dto.GitHubTreeResponse;
import com.upgradeguard.github.dto.RepositorySnapshot;
import com.upgradeguard.github.service.GitHubService;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class DependencyDiscoveryServiceTest {

    @Test
    void parseDependenciesShouldPreserveManagedDependenciesAndImportedBoms() throws Exception {
        GitHubService gitHubService = mock(GitHubService.class);
        DependencyFileDetector fileDetector = new DependencyFileDetector();
        MavenEffectiveModelBuilder modelBuilder = new MavenEffectiveModelBuilder();
        GradleDependencyParser gradleParser = new GradleDependencyParser();

        RepositorySnapshot snapshot = new RepositorySnapshot(
                "example",
                "demo",
                "main",
                "abc123",
                "tree123"
        );

        GitHubTreeResponse tree = new GitHubTreeResponse(
                "tree123",
                "https://api.github.com/repos/example/demo/git/trees/tree123",
                List.of(new GitHubTreeItemResponse("pom.xml", "blob", "sha1", 512L, "https://api.github.com/blob/sha1")),
                false
        );

        String pom = """
            <project xmlns="http://maven.apache.org/POM/4.0.0">
                <modelVersion>4.0.0</modelVersion>
                <groupId>com.example</groupId>
                <artifactId>demo</artifactId>
                <version>1.0.0</version>
                <dependencyManagement>
                    <dependencies>
                        <dependency>
                            <groupId>com.fasterxml.jackson</groupId>
                            <artifactId>jackson-bom</artifactId>
                            <version>2.18.2</version>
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
            </project>
            """;

        BuildFileContent content = new BuildFileContent(
                "pom.xml",
                "pom.xml",
                BuildTool.MAVEN,
                DependencyFileRole.ROOT_BUILD,
                pom
        );

        when(gitHubService.getRepositorySnapshot("https://github.com/example/demo"))
                .thenReturn(snapshot);
        when(gitHubService.getRepositoryTree(snapshot))
                .thenReturn(tree);
        when(gitHubService.getRepositoryBuildFileContents(any(), any()))
                .thenReturn(List.of(content));

        DependencyDiscoveryService service = new DependencyDiscoveryService(
                gitHubService,
                fileDetector,
                modelBuilder,
                gradleParser
        );

        DependencyDiscoveryResult result =
                service.parseDependencies("https://github.com/example/demo");

        assertEquals(1, result.dependencies().size());
        assertEquals("2.18.2", result.dependencies().get(0).version());
        assertEquals(1, result.importedBoms().size());
        assertEquals("jackson-bom", result.importedBoms().get(0).artifactId());
        assertEquals(true, result.managedDependencies().stream()
                .anyMatch(d -> d.artifactId().equals("jackson-databind") && "2.18.2".equals(d.version())));
    }
}
