package com.upgradeguard.dependency.discovery;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class MavenBuildContextGeneratorTest {

    private final MavenBuildContextGenerator generator =
            new MavenBuildContextGenerator(new MavenProfileActivationEvaluator());

    private List<MavenProfileDefinition> sampleProfiles() {
        return List.of(
                new MavenProfileDefinition(
                        "pom.xml", "windows-profile", true, false,
                        null, null, "windows", null, null,
                        null, null, false, false, null, null
                ),
                new MavenProfileDefinition(
                        "pom.xml", "unix-profile", true, false,
                        null, null, "unix", null, null,
                        null, null, false, false, null, null
                ),
                new MavenProfileDefinition(
                        "pom.xml", "dev-default", true, true,
                        null, null, null, null, null,
                        null, null, false, false, null, null
                ),
                new MavenProfileDefinition(
                        "pom.xml", "prod", false, false,
                        null, null, null, null, null,
                        null, null, false, false, null, null
                ),
                new MavenProfileDefinition(
                        "pom.xml", "jdk-21", true, false,
                        "21", null, null, null, null,
                        null, null, false, false, null, null
                )
        );
    }

    @Test
    void shouldRejectNullOrEmptyEnvironmentMatrix() {
        assertThrows(IllegalArgumentException.class,
                () -> generator.generate(sampleProfiles(), null));

        assertThrows(IllegalArgumentException.class,
                () -> generator.generate(
                        sampleProfiles(),
                        new BuildContextGenerationRequest(List.of(), Set.of(), Set.of(), null)
                ));
    }

    @Test
    void shouldGenerateOnlyRequestedEnvironmentsAndEvaluateActiveProfiles() {
        BuildContextGenerationRequest request = new BuildContextGenerationRequest(
                List.of(
                        new SupportedEnvironment(
                                "env-win-jdk21",
                                "21.0.8",
                                "Windows 11",
                                null,
                                "amd64",
                                "10.0",
                                Map.of(),
                                Set.of(),
                                Set.of(),
                                "USER_SUPPLIED"
                        ),
                        new SupportedEnvironment(
                                "env-linux-jdk21-prod",
                                "21.0.8",
                                "Linux",
                                null,
                                "amd64",
                                "6.8.0",
                                Map.of("env", "prod"),
                                Set.of("prod"),
                                Set.of(),
                                "USER_SUPPLIED"
                        ),
                        new SupportedEnvironment(
                                "env-solaris-jdk17",
                                "17.0.12",
                                "CustomOS",
                                null,
                                "amd64",
                                "1.0",
                                Map.of(),
                                Set.of(),
                                Set.of(),
                                "USER_SUPPLIED"
                        )
                ),
                Set.of(),
                Set.of(),
                null
        );

        BuildContextGenerationResult result = generator.generate(sampleProfiles(), request);

        assertEquals(3, result.requestedEnvironmentCount());
        assertEquals(3, result.uniqueContextCount());
        assertEquals(0, result.duplicateCount());

        MavenBuildContext win = result.contexts().get(0);
        assertEquals("env-win-jdk21", win.contextId());
        assertEquals("windows", win.osFamily());
        assertEquals(Set.of("jdk-21", "windows-profile"), win.activeProfiles());
        assertEquals("21.0.8", win.systemProperties().get("java.version"));
        assertEquals("Windows 11", win.systemProperties().get("os.name"));
        assertEquals("USER_SUPPLIED", win.origin());

        MavenBuildContext linuxProd = result.contexts().get(1);
        assertEquals("env-linux-jdk21-prod", linuxProd.contextId());
        assertEquals("unix", linuxProd.osFamily());
        assertEquals(Set.of("jdk-21", "prod", "unix-profile"), linuxProd.activeProfiles());
        assertFalse(linuxProd.activeProfiles().contains("dev-default"));

        MavenBuildContext custom = result.contexts().get(2);
        assertEquals("env-solaris-jdk17", custom.contextId());
        assertNull(custom.osFamily());
        assertEquals(Set.of("dev-default"), custom.activeProfiles());
        assertEquals(1, result.activeProfileDefinitionsByContextId().get("env-solaris-jdk17").size());
    }

    @Test
    void shouldRespectGlobalAndPerEnvironmentDeactivationOverrides() {
        BuildContextGenerationRequest request = new BuildContextGenerationRequest(
                List.of(
                        new SupportedEnvironment(
                                "env-linux",
                                "21.0.8",
                                "Linux",
                                "unix",
                                "amd64",
                                "6.8.0",
                                Map.of(),
                                Set.of("prod"),
                                Set.of("unix-profile"),
                                null
                        )
                ),
                Set.of(),
                Set.of("prod"),
                null
        );

        BuildContextGenerationResult result = generator.generate(sampleProfiles(), request);
        MavenBuildContext ctx = result.contexts().get(0);

        // Global inactive profile "prod" overrides per-environment explicit active "prod".
        assertFalse(ctx.activeProfiles().contains("prod"));
        assertFalse(ctx.activeProfiles().contains("unix-profile"));
        assertTrue(ctx.activeProfiles().contains("jdk-21"));
        assertEquals(Set.of("prod", "unix-profile"), ctx.deactivatedProfiles());
        assertTrue(ctx.origin().contains("EXPLICIT_ENVIRONMENT_MATRIX"));
    }

    @Test
    void shouldDeduplicateEquivalentEnvironmentsAndPreserveOrder() {
        BuildContextGenerationRequest request = new BuildContextGenerationRequest(
                List.of(
                        new SupportedEnvironment(
                                "env-1",
                                "21.0.8",
                                "Linux",
                                null,
                                "amd64",
                                "6.8.0",
                                Map.of("b", "2", "a", "1"),
                                Set.of("prod"),
                                Set.of(),
                                null
                        ),
                        new SupportedEnvironment(
                                "env-2-dup",
                                "21.0.8",
                                "linux",
                                "UNIX",
                                "AMD64",
                                "6.8.0",
                                Map.of("a", "1", "b", "2"),
                                Set.of("prod"),
                                Set.of(),
                                null
                        )
                ),
                Set.of(),
                Set.of(),
                null
        );

        BuildContextGenerationResult result = generator.generate(sampleProfiles(), request);

        assertEquals(2, result.requestedEnvironmentCount());
        assertEquals(1, result.uniqueContextCount());
        assertEquals(1, result.duplicateCount());
        assertEquals("env-1", result.contexts().get(0).contextId());
        assertTrue(result.notes().stream().anyMatch(n -> n.contains("env-2-dup")));
    }

    @Test
    void shouldHandleEmptyDiscoveredProfilesAndNotOverwriteExplicitSystemProperties() {
        BuildContextGenerationRequest request = new BuildContextGenerationRequest(
                List.of(
                        new SupportedEnvironment(
                                null,
                                "21.0.8",
                                "Linux",
                                "unix",
                                "amd64",
                                "6.8.0",
                                Map.of("java.version", "21.0.99"),
                                Set.of(),
                                Set.of(),
                                null
                        )
                ),
                Set.of(),
                Set.of(),
                null
        );

        BuildContextGenerationResult result = generator.generate(List.of(), request);

        assertEquals(1, result.uniqueContextCount());
        MavenBuildContext ctx = result.contexts().get(0);
        assertEquals("ctx-001", ctx.contextId());
        assertEquals(Set.of(), ctx.activeProfiles());
        assertEquals("21.0.99", ctx.systemProperties().get("java.version"));
        assertTrue(result.notes().stream().anyMatch(n -> n.contains("No Maven profiles")));
    }

    @Test
    void shouldDisambiguateDuplicateRequestedIdsForDistinctEnvironments() {
        BuildContextGenerationRequest request = new BuildContextGenerationRequest(
                List.of(
                        new SupportedEnvironment("same-id", "17.0.12", "Linux", null, "amd64", "6.8", Map.of(), Set.of(), Set.of(), null),
                        new SupportedEnvironment("same-id", "21.0.8", "Linux", null, "amd64", "6.8", Map.of(), Set.of(), Set.of(), null)
                ),
                Set.of(),
                Set.of(),
                null
        );

        BuildContextGenerationResult result = generator.generate(sampleProfiles(), request);

        assertEquals(2, result.uniqueContextCount());
        assertEquals("same-id", result.contexts().get(0).contextId());
        assertEquals("same-id-2", result.contexts().get(1).contextId());
    }

    @Test
    void shouldDeriveMacFamilyAndStillMatchUnixFamilyProfiles() {
        BuildContextGenerationRequest request = new BuildContextGenerationRequest(
                List.of(
                        new SupportedEnvironment(
                                "env-mac",
                                "21.0.8",
                                "Mac OS X",
                                null,
                                "aarch64",
                                "14.5",
                                Map.of(),
                                Set.of(),
                                Set.of(),
                                null
                        )
                ),
                Set.of(),
                Set.of(),
                null
        );

        BuildContextGenerationResult result = generator.generate(sampleProfiles(), request);
        MavenBuildContext ctx = result.contexts().get(0);

        assertEquals("mac", ctx.osFamily());
        assertTrue(ctx.activeProfiles().contains("unix-profile"));
        assertTrue(ctx.activeProfiles().contains("jdk-21"));
    }

    @Test
    void shouldKeepUserAndSystemPropertiesSeparateAndNotDeduplicateAcrossCategories() {
        List<MavenProfileDefinition> profiles = List.of(
                new MavenProfileDefinition(
                        "pom.xml", "prod-prop", true, false,
                        null, null, null, null, null,
                        "env", "prod", false, false, null, null
                )
        );

        BuildContextGenerationRequest request = new BuildContextGenerationRequest(
                List.of(
                        new SupportedEnvironment(
                                "env-sys", "21.0.8", "Linux", "unix", "amd64", "6.8.0",
                                Map.of("env", "prod"), Map.of(),
                                Set.of(), Set.of(), null
                        ),
                        new SupportedEnvironment(
                                "env-user", "21.0.8", "Linux", "unix", "amd64", "6.8.0",
                                Map.of("env", "dev"), Map.of("env", "prod"),
                                Set.of(), Set.of(), null
                        )
                ),
                Set.of(), Set.of(), null
        );

        BuildContextGenerationResult result = generator.generate(profiles, request);

        assertEquals(2, result.uniqueContextCount());
        assertEquals(0, result.duplicateCount());

        MavenBuildContext sysCtx = result.contexts().get(0);
        assertEquals("prod", sysCtx.systemProperties().get("env"));
        assertTrue(sysCtx.userProperties().isEmpty());
        assertEquals(Set.of("prod-prop"), sysCtx.activeProfiles());

        MavenBuildContext userCtx = result.contexts().get(1);
        assertEquals("dev", userCtx.systemProperties().get("env"));
        assertEquals("prod", userCtx.userProperties().get("env"));
        assertEquals(Set.of("prod-prop"), userCtx.activeProfiles());
    }
}
