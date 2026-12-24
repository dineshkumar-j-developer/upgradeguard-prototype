package com.upgradeguard.dependency.upgrade;

import com.upgradeguard.dependency.discovery.BuildContextGenerationRequest;
import com.upgradeguard.dependency.discovery.BuildContextGenerationResult;
import com.upgradeguard.dependency.discovery.BuildFileContent;
import com.upgradeguard.dependency.discovery.MavenBuildContext;
import com.upgradeguard.dependency.discovery.MavenBuildContextGenerator;
import com.upgradeguard.dependency.discovery.MavenProfileDefinition;
import com.upgradeguard.dependency.discovery.MavenProfileDiscovery;
import com.upgradeguard.dependency.graph.ContextDependencyGraphResult;
import com.upgradeguard.dependency.graph.MavenDependencyGraphService;
import com.upgradeguard.dependency.graph.MavenResolverConfiguration;
import com.upgradeguard.dependency.reduction.ContextReductionResult;
import com.upgradeguard.dependency.reduction.ContextReductionService;
import com.upgradeguard.dependency.signature.ImpactSignature;
import com.upgradeguard.dependency.signature.ImpactSignatureGenerator;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Orchestrates the complete UpgradeGuard analysis pipeline:
 * profile discovery -> explicit-matrix build-context generation ->
 * before-upgrade graph resolution -> isolated upgrade application ->
 * after-upgrade graph resolution -> before/after comparison ->
 * deterministic impact signatures -> coverage-preserving context reduction.
 */
@Service
public class UpgradeAnalysisService {

    private final MavenProfileDiscovery profileDiscovery;
    private final MavenBuildContextGenerator contextGenerator;
    private final MavenDependencyGraphService graphService;
    private final MavenUpgradeApplier upgradeApplier;
    private final DependencyGraphComparator graphComparator;
    private final ImpactSignatureGenerator signatureGenerator;
    private final ContextReductionService reductionService;

    public UpgradeAnalysisService(
            MavenProfileDiscovery profileDiscovery,
            MavenBuildContextGenerator contextGenerator,
            MavenDependencyGraphService graphService,
            MavenUpgradeApplier upgradeApplier,
            DependencyGraphComparator graphComparator,
            ImpactSignatureGenerator signatureGenerator,
            ContextReductionService reductionService
    ) {
        this.profileDiscovery = Objects.requireNonNull(profileDiscovery);
        this.contextGenerator = Objects.requireNonNull(contextGenerator);
        this.graphService = Objects.requireNonNull(graphService);
        this.upgradeApplier = Objects.requireNonNull(upgradeApplier);
        this.graphComparator = Objects.requireNonNull(graphComparator);
        this.signatureGenerator = Objects.requireNonNull(signatureGenerator);
        this.reductionService = Objects.requireNonNull(reductionService);
    }

    public UpgradeAnalysisResult analyze(
            List<BuildFileContent> buildFiles,
            BuildContextGenerationRequest contextRequest,
            UpgradeProposal proposal,
            MavenResolverConfiguration resolverConfiguration
    ) throws IOException {
        Objects.requireNonNull(buildFiles, "buildFiles must not be null");
        Objects.requireNonNull(contextRequest, "contextRequest must not be null");
        Objects.requireNonNull(proposal, "proposal must not be null");
        Objects.requireNonNull(resolverConfiguration, "resolverConfiguration must not be null");

        List<MavenProfileDefinition> discoveredProfiles = profileDiscovery.discover(buildFiles);
        BuildContextGenerationResult contextResult = contextGenerator.generate(discoveredProfiles, contextRequest);
        List<MavenBuildContext> contexts = contextResult.contexts();

        List<ContextDependencyGraphResult> beforeGraphs =
                graphService.resolveForContexts(buildFiles, contexts, resolverConfiguration);

        List<ContextDependencyGraphResult> afterGraphs = new ArrayList<>(contexts.size());
        List<ContextUpgradeComparisonResult> comparisons = new ArrayList<>(contexts.size());

        for (int i = 0; i < contexts.size(); i++) {
            MavenBuildContext context = contexts.get(i);
            ContextDependencyGraphResult beforeGraph = beforeGraphs.get(i);

            Set<String> activeProfileIds = new LinkedHashSet<>(beforeGraph.activeProfileIds());
            UpgradeApplicationResult applied = upgradeApplier.apply(buildFiles, proposal, activeProfileIds);

            ContextDependencyGraphResult afterGraph =
                    graphService.resolveForContexts(applied.modifiedBuildFiles(), List.of(context), resolverConfiguration)
                            .get(0);

            afterGraphs.add(afterGraph);
            comparisons.add(graphComparator.compare(beforeGraph, afterGraph, applied.modifications()));
        }

        List<ImpactSignature> signatures = signatureGenerator.generateAll(comparisons);
        ContextReductionResult reductionResult = reductionService.reduce(signatures);

        return new UpgradeAnalysisResult(
                proposal,
                discoveredProfiles,
                contextResult,
                beforeGraphs,
                afterGraphs,
                comparisons,
                signatures,
                reductionResult
        );
    }
}
