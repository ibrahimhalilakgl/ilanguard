package com.ilanguard.rules;

import java.util.List;

/**
 * Bir ilanın değerlendirme sonucu: bulgular ve bunlardan türeyen durum.
 */
public record Evaluation(ListingStatus status, List<Finding> findings) {

    public Evaluation {
        findings = List.copyOf(findings);
    }

    /**
     * En az bir ERROR varsa REJECTED, yoksa en az bir WARNING varsa FLAGGED, hiç bulgu yoksa APPROVED.
     */
    public static Evaluation of(List<Finding> findings) {
        boolean hasError = findings.stream().anyMatch(f -> f.severity() == Severity.ERROR);
        if (hasError) {
            return new Evaluation(ListingStatus.REJECTED, findings);
        }
        if (!findings.isEmpty()) {
            return new Evaluation(ListingStatus.FLAGGED, findings);
        }
        return new Evaluation(ListingStatus.APPROVED, findings);
    }
}
