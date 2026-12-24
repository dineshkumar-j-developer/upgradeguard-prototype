package com.upgradeguard.dependency.signature;

/**
 * Deterministic impact signature summarizing the dependency-graph impact of a
 * proposed upgrade for a specific build context.
 *
 * <p>Retains both the canonical JSON and structured {@link ImpactSignaturePayload}
 * alongside the SHA-256 hash so callers can explain why two contexts match or
 * differ. Matching signatures indicate equivalence <em>only</em> with respect to
 * the dependency-impact dimensions captured in {@link #payload()} — never
 * complete build or runtime equivalence.
 */
public record ImpactSignature(
        String contextId,
        String signatureHash,
        String canonicalJson,
        ImpactSignaturePayload payload,
        String equivalenceScope
) {
}
