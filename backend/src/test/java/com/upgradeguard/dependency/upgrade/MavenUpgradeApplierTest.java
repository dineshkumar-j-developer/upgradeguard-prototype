package com.upgradeguard.dependency.upgrade;

import com.upgradeguard.dependency.discovery.BuildFileContent;
import com.upgradeguard.dependency.discovery.BuildTool;
import com.upgradeguard.dependency.discovery.DependencyFileRole;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class MavenUpgradeApplierTest {

    private final MavenUpgradeApplier applier = new MavenUpgradeApplier();

    private BuildFileContent pom(String path, DependencyFileRole role, String xml) {
        return new BuildFileContent("pom.xml", path, BuildTool.MAVEN, role, xml);
    }

    @Test
    void shouldUpdateOnlyTargetedDirectDependencyAndPreserveUnrelatedSameVersion() throws Exception {
        String xml = """
                <project xmlns="http://maven.apache.org/POM/4.0.0">
                    <modelVersion>4.0.0</modelVersion>
                    <groupId>com.example</groupId>
                    <artifactId>demo</artifactId>
                    <version>1.0.0</version>
                    <dependencies>
                        <dependency>
                            <groupId>com.lib</groupId>
                            <artifactId>target</artifactId>
                            <version>1.0.0</version>
                        </dependency>
                        <dependency>
                            <groupId>com.lib</groupId>
                            <artifactId>other</artifactId>
                            <version>1.0.0</version>
                        </dependency>
                    </dependencies>
                </project>
                """;
        List<BuildFileContent> originals = List.of(pom("pom.xml", DependencyFileRole.ROOT_BUILD, xml));

        UpgradeApplicationResult result = applier.apply(
                originals,
                new UpgradeProposal("com.lib", "target", "1.0.0", "2.0.0"),
                Set.of()
        );

        assertEquals(1, result.appliedCount());
        assertEquals(UpgradeOriginType.DIRECT_DEPENDENCY, result.modifications().get(0).originType());
        assertEquals("1.0.0", result.modifications().get(0).previousValue());
        assertEquals("2.0.0", result.modifications().get(0).newValue());

        String updated = result.modifiedBuildFiles().get(0).content();
        // target updated, project version and other dependency remain 1.0.0
        assertTrue(updated.contains("<artifactId>target</artifactId>"));
        assertTrue(updated.contains("<version>2.0.0</version>"));
        assertTrue(updated.contains("<version>1.0.0</version>"));
        // Original untouched
        assertFalse(originals.get(0).content().contains("2.0.0"));
    }

    @Test
    void shouldUpdateInheritedPropertyInParentPom() throws Exception {
        String parent = """
                <project xmlns="http://maven.apache.org/POM/4.0.0">
                    <modelVersion>4.0.0</modelVersion>
                    <groupId>com.example</groupId>
                    <artifactId>parent</artifactId>
                    <version>1.0.0</version>
                    <packaging>pom</packaging>
                    <properties>
                        <target.version>1.2.0</target.version>
                    </properties>
                </project>
                """;
        String child = """
                <project xmlns="http://maven.apache.org/POM/4.0.0">
                    <modelVersion>4.0.0</modelVersion>
                    <parent>
                        <groupId>com.example</groupId>
                        <artifactId>parent</artifactId>
                        <version>1.0.0</version>
                        <relativePath>../pom.xml</relativePath>
                    </parent>
                    <artifactId>child</artifactId>
                    <dependencies>
                        <dependency>
                            <groupId>com.lib</groupId>
                            <artifactId>target</artifactId>
                            <version>${target.version}</version>
                        </dependency>
                    </dependencies>
                </project>
                """;

        UpgradeApplicationResult result = applier.apply(
                List.of(
                        pom("pom.xml", DependencyFileRole.ROOT_BUILD, parent),
                        pom("child/pom.xml", DependencyFileRole.MODULE_BUILD, child)
                ),
                new UpgradeProposal("com.lib", "target", "1.2.0", "2.1.0"),
                Set.of()
        );

        assertEquals(1, result.appliedCount());
        AppliedUpgradeModification mod = result.modifications().get(0);
        assertEquals("pom.xml", mod.sourceFile());
        assertEquals(UpgradeOriginType.PARENT_POM, mod.originType());
        assertEquals("target.version", mod.propertyName());
        assertTrue(result.modifiedBuildFiles().get(0).content().contains("<target.version>2.1.0</target.version>"));
        assertTrue(result.modifiedBuildFiles().get(1).content().contains("${target.version}"));
    }

    @Test
    void shouldUpdateActiveProfileOnlyAndIgnoreInactiveProfile() throws Exception {
        String xml = """
                <project xmlns="http://maven.apache.org/POM/4.0.0">
                    <modelVersion>4.0.0</modelVersion>
                    <groupId>com.example</groupId>
                    <artifactId>profiles-demo</artifactId>
                    <version>1.0.0</version>
                    <profiles>
                        <profile>
                            <id>active-p</id>
                            <dependencies>
                                <dependency>
                                    <groupId>com.lib</groupId>
                                    <artifactId>target</artifactId>
                                    <version>1.0.0</version>
                                </dependency>
                            </dependencies>
                        </profile>
                        <profile>
                            <id>inactive-p</id>
                            <dependencies>
                                <dependency>
                                    <groupId>com.lib</groupId>
                                    <artifactId>target</artifactId>
                                    <version>1.0.0</version>
                                </dependency>
                            </dependencies>
                        </profile>
                    </profiles>
                </project>
                """;

        UpgradeApplicationResult result = applier.apply(
                List.of(pom("pom.xml", DependencyFileRole.ROOT_BUILD, xml)),
                new UpgradeProposal("com.lib", "target", "1.0.0", "3.0.0"),
                Set.of("active-p")
        );

        assertEquals(1, result.appliedCount());
        AppliedUpgradeModification mod = result.modifications().get(0);
        assertEquals(UpgradeOriginType.PROFILE_DEPENDENCY, mod.originType());
        assertTrue(mod.locationDetail().contains("active-p"));
        String updated = result.modifiedBuildFiles().get(0).content();
        assertTrue(updated.contains("3.0.0"));
        assertTrue(updated.contains("1.0.0"));
    }

    @Test
    void shouldAddDependencyManagementOverrideWhenBomManagesTarget() throws Exception {
        String xml = """
                <project xmlns="http://maven.apache.org/POM/4.0.0">
                    <modelVersion>4.0.0</modelVersion>
                    <groupId>com.example</groupId>
                    <artifactId>bom-demo</artifactId>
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

        UpgradeApplicationResult result = applier.apply(
                List.of(pom("pom.xml", DependencyFileRole.ROOT_BUILD, xml)),
                new UpgradeProposal("com.fasterxml.jackson.core", "jackson-databind", "2.18.2", "2.18.3"),
                Set.of()
        );

        assertEquals(1, result.appliedCount());
        assertEquals(UpgradeOriginType.IMPORTED_BOM, result.modifications().get(0).originType());
        String updated = result.modifiedBuildFiles().get(0).content();
        assertTrue(updated.indexOf("jackson-databind") < updated.indexOf("jackson-bom"));
        assertTrue(updated.contains("<version>2.18.3</version>"));
    }
}
