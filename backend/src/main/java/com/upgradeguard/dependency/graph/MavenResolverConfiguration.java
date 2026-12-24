package com.upgradeguard.dependency.graph;

import com.upgradeguard.dependency.discovery.EffectiveRepository;

import java.nio.file.Path;
import java.util.List;

/**
 * Explicit, secure configuration for Apache Maven Resolver sessions.
 *
 * <p>Keeps local repository storage configurable (so tests never pollute the
 * user's normal {@code ~/.m2/repository}), applies connection/read timeouts,
 * caps traversal depth, and prevents untrusted POMs from enabling {@code file:}
 * repositories unless explicitly permitted.
 */
public record MavenResolverConfiguration(
        Path localRepositoryDirectory,
        List<EffectiveRepository> additionalRepositories,
        boolean mavenCentralEnabled,
        boolean allowPomRepositories,
        boolean allowPomFileRepositories,
        boolean offline,
        int connectTimeoutMs,
        int requestTimeoutMs,
        int maxDepth
) {
    public static final String MAVEN_CENTRAL_URL = "https://repo.maven.apache.org/maven2/";

    public MavenResolverConfiguration {
        if (localRepositoryDirectory == null) {
            throw new IllegalArgumentException("localRepositoryDirectory must not be null");
        }
        if (connectTimeoutMs <= 0) {
            throw new IllegalArgumentException("connectTimeoutMs must be positive");
        }
        if (requestTimeoutMs <= 0) {
            throw new IllegalArgumentException("requestTimeoutMs must be positive");
        }
        if (maxDepth <= 0) {
            throw new IllegalArgumentException("maxDepth must be positive");
        }
        additionalRepositories = additionalRepositories == null
                ? List.of()
                : List.copyOf(additionalRepositories);
    }

    public static MavenResolverConfiguration defaultConfig(Path localRepositoryDirectory) {
        return new MavenResolverConfiguration(
                localRepositoryDirectory,
                List.of(),
                true,
                true,
                false,
                false,
                10_000,
                20_000,
                50
        );
    }

    /**
     * Configuration that resolves strictly against caller-supplied fixture
     * repositories (such as local {@code file://} Maven repositories in tests)
     * without contacting Maven Central or honoring POM-declared repositories.
     */
    public static MavenResolverConfiguration localFixtureRepositories(
            Path localRepositoryDirectory,
            List<EffectiveRepository> fixtureRepositories
    ) {
        return new MavenResolverConfiguration(
                localRepositoryDirectory,
                fixtureRepositories,
                false,
                false,
                false,
                false,
                5_000,
                10_000,
                50
        );
    }
}
