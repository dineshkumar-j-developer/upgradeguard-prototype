package com.upgradeguard.dependency.graph;

import com.upgradeguard.dependency.discovery.BuildFileContent;
import com.upgradeguard.dependency.discovery.BuildTool;
import com.upgradeguard.dependency.discovery.DependencyFileRole;
import com.upgradeguard.dependency.discovery.MavenBuildContext;
import com.upgradeguard.dependency.discovery.MavenEffectiveModelBuilder;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Network-dependent integration test verifying Maven Central resolution,
 * imported BOM-managed versions, and transitive graph construction via
 * Apache Maven Resolver. Excluded from normal offline runs via {@code @Tag("network")}.
 */
@Tag("network")
class MavenCentralGraphIntegrationTest {

    @TempDir
    Path tempDir;

    @Test
    void shouldResolveImportedJacksonBomAndTransitiveDependenciesFromMavenCentral() throws Exception {
        String pom = """
                <project xmlns="http://maven.apache.org/POM/4.0.0">
                    <modelVersion>4.0.0</modelVersion>
                    <groupId>com.upgradeguard.test</groupId>
                    <artifactId>central-bom-check</artifactId>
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

        BuildFileContent file = new BuildFileContent(
                "pom.xml", "pom.xml", BuildTool.MAVEN, DependencyFileRole.ROOT_BUILD, pom
        );
        MavenBuildContext context = new MavenBuildContext(
                "central-bom", "21.0.8", "Linux", null, "amd64", "6.8.0",
                Map.of(), Map.of(), null, Set.of(), Set.of(), Set.of(), Set.of(), "NETWORK_TEST"
        );

        Path isolatedLocalRepo = tempDir.resolve("central-local-repo");
        MavenResolverConfiguration config = MavenResolverConfiguration.defaultConfig(isolatedLocalRepo);
        MavenDependencyGraphService service = new MavenDependencyGraphService(new MavenEffectiveModelBuilder());

        ContextDependencyGraphResult result = service.resolveForContext(List.of(file), context, config);

        assertEquals(ResolutionStatus.SUCCESS, result.status());
        ModuleDependencyGraph graph = result.moduleGraphs().get(0);
        Set<String> coords = graph.nodes().stream()
                .map(n -> n.groupId() + ":" + n.artifactId() + ":" + n.version())
                .collect(Collectors.toSet());

        assertTrue(coords.contains("com.fasterxml.jackson.core:jackson-databind:2.18.2"));
        assertTrue(coords.contains("com.fasterxml.jackson.core:jackson-core:2.18.2"));
        assertTrue(coords.contains("com.fasterxml.jackson.core:jackson-annotations:2.18.2"));
        assertTrue(graph.nodes().stream().allMatch(DependencyNodeInfo::resolved));
    }
}
