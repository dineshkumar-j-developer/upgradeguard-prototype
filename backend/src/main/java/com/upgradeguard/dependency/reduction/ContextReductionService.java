package com.upgradeguard.dependency.reduction;

import com.upgradeguard.dependency.signature.ImpactSignature;
import com.upgradeguard.dependency.signature.ImpactSignatureGenerator;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

/**
 * Groups build contexts by canonical {@link ImpactSignature} and selects one
 * deterministic representative context per group.
 *
 * <p>Representative selection is purely deterministic (lexicographically first
 * {@code contextId} in each group) and never random.
 */
@Service
public class ContextReductionService {

    private static final List<String> STANDARD_LIMITATIONS = List.of(
            "Signature-based grouping guarantees equivalence only across the dependency-graph impact dimensions captured in each ImpactSignaturePayload.",
            "It does not guarantee identical compilation behavior, test outcomes, bytecode compatibility, plugin execution, or OS/JVM runtime behavior.",
            "Contexts with different resolution statuses (e.g., SUCCESS vs PARTIAL vs FAILED) or different unresolved artifacts are strictly placed in separate groups."
    );

    public ContextReductionResult reduce(List<ImpactSignature> signatures) {
        if (signatures == null || signatures.isEmpty()) {
            return new ContextReductionResult(
                    0,
                    0,
                    0,
                    0,
                    0,
                    0.0,
                    List.of(),
                    STANDARD_LIMITATIONS
            );
        }

        // Group deterministically by SHA-256 signature hash.
        Map<String, List<ImpactSignature>> grouped = new TreeMap<>();
        for (ImpactSignature signature : signatures) {
            Objects.requireNonNull(signature, "signature entry must not be null");
            grouped.computeIfAbsent(signature.signatureHash(), k -> new ArrayList<>())
                    .add(signature);
        }

        // Build groups sorted deterministically by representative contextId.
        List<ContextGroup> groups = new ArrayList<>(grouped.size());
        List<List<ImpactSignature>> orderedBuckets = grouped.values().stream()
                .map(list -> list.stream()
                        .sorted(Comparator.comparing(ImpactSignature::contextId))
                        .toList())
                .sorted(Comparator.comparing(list -> list.get(0).contextId()))
                .toList();

        for (int i = 0; i < orderedBuckets.size(); i++) {
            List<ImpactSignature> members = orderedBuckets.get(i);
            ImpactSignature representative = members.get(0);
            List<String> memberIds = members.stream()
                    .map(ImpactSignature::contextId)
                    .toList();
            String groupId = String.format("group-%d", i + 1);

            groups.add(new ContextGroup(
                    groupId,
                    representative.signatureHash(),
                    representative.contextId(),
                    "DETERMINISTIC_FIRST_CONTEXT_ID",
                    memberIds,
                    memberIds.size(),
                    representative.payload().beforeStatus(),
                    representative.payload().afterStatus(),
                    representative.payload(),
                    ImpactSignatureGenerator.EQUIVALENCE_SCOPE
            ));
        }

        int originalCount = signatures.size();
        int groupCount = groups.size();
        int reductionCount = originalCount - groupCount;
        double reductionPercentage = BigDecimal
                .valueOf(((double) reductionCount / (double) originalCount) * 100.0)
                .setScale(2, RoundingMode.HALF_UP)
                .doubleValue();

        return new ContextReductionResult(
                originalCount,
                groupCount,
                groupCount,
                groupCount,
                reductionCount,
                reductionPercentage,
                groups,
                STANDARD_LIMITATIONS
        );
    }
}
