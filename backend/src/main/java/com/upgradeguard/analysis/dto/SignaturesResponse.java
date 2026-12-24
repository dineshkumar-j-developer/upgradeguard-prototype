package com.upgradeguard.analysis.dto;

import com.upgradeguard.dependency.signature.ImpactSignature;

import java.util.List;

public record SignaturesResponse(
        String analysisId,
        String projectId,
        int signatureCount,
        int distinctSignatureCount,
        List<ImpactSignature> signatures
) {
}
