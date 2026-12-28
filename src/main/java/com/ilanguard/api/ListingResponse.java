package com.ilanguard.api;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import com.ilanguard.listing.Listing;
import com.ilanguard.rules.Finding;
import com.ilanguard.rules.ListingStatus;
import com.ilanguard.rules.Severity;

/**
 * Bir ilanın API'deki görünümü.
 */
public record ListingResponse(
        Long id,
        String title,
        String brand,
        String model,
        int modelYear,
        int mileageKm,
        BigDecimal price,
        String licenseCode,
        ListingStatus status,
        List<FindingResponse> findings,
        Instant createdAt,
        Instant reviewedAt) {

    public record FindingResponse(Finding code, Severity severity, String message) {

        static FindingResponse from(Finding finding) {
            return new FindingResponse(finding, finding.severity(), finding.message());
        }
    }

    public static ListingResponse from(Listing listing) {
        return new ListingResponse(
                listing.getId(),
                listing.getTitle(),
                listing.getBrand(),
                listing.getModel(),
                listing.getModelYear(),
                listing.getMileageKm(),
                listing.getPrice(),
                listing.getLicenseCode(),
                listing.getStatus(),
                listing.getFindings().stream().map(FindingResponse::from).toList(),
                listing.getCreatedAt(),
                listing.getReviewedAt());
    }
}
