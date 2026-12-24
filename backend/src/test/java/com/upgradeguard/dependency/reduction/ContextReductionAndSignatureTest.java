package com.upgradeguard.dependency.reduction;

import com.upgradeguard.dependency.graph.DependencyNodeInfo;
import com.upgradeguard.dependency.graph.ResolutionStatus;
import com.upgradeguard.dependency.graph.UnresolvedArtifactInfo;
import com.upgradeguard.dependency.signature.ImpactSignature;
import com.upgradeguard.dependency.signature.ImpactSignatureGenerator;
import com.upgradeguard.dependency.upgrade.ContextUpgradeComparisonResult;
import com.upgradeguard.dependency.upgrade.ModuleGraphComparison;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ContextReductionAndSignatureTest {

    private final ImpactSignatureGenerator signatureGenerator = new ImpactSignatureGenerator();
    private final ContextReductionService reductionService = new ContextReductionService();

    @Test
    void shouldHandleEmptyInputSafely() {
        ContextReductionResult result = reductionService.reduce(List.of());
        assertEquals(0, result.originalContextCount());
        assertEquals(0, result.distinctSignatureCount());
        assertEquals(0, result.groupCount());
        assertEquals(0, result.representativeContextCount());
        assertEquals(0, result.reductionCount());
        assertEquals(0.0, result.reductionPercentage());
        assertTrue(result.groups().isEmpty());
        assertFalse(result.limitations().isEmpty());
    }

    @Test
    void shouldGroupIdenticalSignaturesAndSelectDeterministicRepresentatives() {
        DependencyNodeInfo depA = new DependencyNodeInfo(
                "com.lib:new-a:jar:1.0.0", "com.lib", "new-a", "1.0.0", "jar", "",
                "compile", false, false, 2, true, false, false, List.of(), List.of(), null
        );
        DependencyNodeInfo depB = new DependencyNodeInfo(
                "com.lib:new-b:jar:2.0.0", "com.lib", "new-b", "2.0.0", "jar", "",
                "compile", false, false, 2, true, false, false, List.of(), List.of(), null
        );

        ContextUpgradeComparisonResult c4 = comparison("C4", ResolutionStatus.SUCCESS, ResolutionStatus.SUCCESS, List.of(depA), List.of());
        ContextUpgradeComparisonResult c1 = comparison("C1", ResolutionStatus.SUCCESS, ResolutionStatus.SUCCESS, List.of(depA), List.of());
        ContextUpgradeComparisonResult c3 = comparison("C3", ResolutionStatus.SUCCESS, ResolutionStatus.SUCCESS, List.of(depB), List.of());
        ContextUpgradeComparisonResult c2 = comparison("C2", ResolutionStatus.SUCCESS, ResolutionStatus.SUCCESS, List.of(depA), List.of());

        List<ImpactSignature> sigs = signatureGenerator.generateAll(List.of(c4, c1, c3, c2));

        // C1, C2, C4 must share exact same hash; C3 must differ.
        assertEquals(sigs.get(0).signatureHash(), sigs.get(1).signatureHash());
        assertEquals(sigs.get(1).signatureHash(), sigs.get(3).signatureHash());
        assertNotEquals(sigs.get(1).signatureHash(), sigs.get(2).signatureHash());

        ContextReductionResult reduction = reductionService.reduce(sigs);

        assertEquals(4, reduction.originalContextCount());
        assertEquals(2, reduction.distinctSignatureCount());
        assertEquals(2, reduction.groupCount());
        assertEquals(2, reduction.representativeContextCount());
        assertEquals(2, reduction.reductionCount());
        assertEquals(50.0, reduction.reductionPercentage());

        ContextGroup g1 = reduction.groups().get(0);
        assertEquals("C1", g1.representativeContextId());
        assertEquals(List.of("C1", "C2", "C4"), g1.memberContextIds());
        assertEquals(3, g1.memberCount());

        ContextGroup g2 = reduction.groups().get(1);
        assertEquals("C3", g2.representativeContextId());
        assertEquals(List.of("C3"), g2.memberContextIds());
        assertEquals(1, g2.memberCount());
    }

    @Test
    void shouldNeverGroupFailedAndSucceededContextsWithEmptyDiffs() {
        ContextUpgradeComparisonResult succeeded = comparison(
                "ctx-ok", ResolutionStatus.SUCCESS, ResolutionStatus.SUCCESS, List.of(), List.of()
        );
        ContextUpgradeComparisonResult failed = comparison(
                "ctx-fail", ResolutionStatus.SUCCESS, ResolutionStatus.FAILED, List.of(),
                List.of(new UnresolvedArtifactInfo("com.lib:missing:jar:9.9.9", "Not found", "central"))
        );

        List<ImpactSignature> sigs = signatureGenerator.generateAll(List.of(succeeded, failed));
        assertNotEquals(sigs.get(0).signatureHash(), sigs.get(1).signatureHash());

        ContextReductionResult reduction = reductionService.reduce(sigs);
        assertEquals(2, reduction.groupCount());
        assertEquals(0, reduction.reductionCount());
        assertEquals(0.0, reduction.reductionPercentage());
    }

    @Test
    void shouldProduceIdenticalSignatureRegardlessOfInputDependencyOrder() {
        DependencyNodeInfo depA = new DependencyNodeInfo(
                "com.lib:a:jar:1.0.0", "com.lib", "a", "1.0.0", "jar", "",
                "compile", false, false, 2, true, false, false, List.of(), List.of(), null
        );
        DependencyNodeInfo depB = new DependencyNodeInfo(
                "com.lib:b:jar:1.0.0", "com.lib", "b", "1.0.0", "jar", "",
                "compile", false, false, 2, true, false, false, List.of(), List.of(), null
        );

        ImpactSignature s1 = signatureGenerator.generate(
                comparison("ctx-1", ResolutionStatus.SUCCESS, ResolutionStatus.SUCCESS, List.of(depA, depB), List.of())
        );
        ImpactSignature s2 = signatureGenerator.generate(
                comparison("ctx-2", ResolutionStatus.SUCCESS, ResolutionStatus.SUCCESS, List.of(depB, depA), List.of())
        );

        assertEquals(s1.signatureHash(), s2.signatureHash());
        assertEquals(s1.canonicalJson(), s2.canonicalJson());
    }

    private ContextUpgradeComparisonResult comparison(
            String contextId,
            ResolutionStatus beforeStatus,
            ResolutionStatus afterStatus,
            List<DependencyNodeInfo> added,
            List<UnresolvedArtifactInfo> afterUnresolved
    ) {
        ModuleGraphComparison module = new ModuleGraphComparison(
                "pom.xml",
                beforeStatus,
                afterStatus,
                added,
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                afterUnresolved
        );
        return new ContextUpgradeComparisonResult(
                contextId,
                List.of(),
                beforeStatus,
                afterStatus,
                List.of(),
                List.of(module),
                module.hasGraphChanges(),
                module.hasPotentialConflicts(),
                module.hasResolutionFailures(),
                module.hasResolutionFailures() ? "failure" : null
        );
    }
}
