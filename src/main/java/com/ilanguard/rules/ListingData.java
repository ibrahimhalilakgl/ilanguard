package com.ilanguard.rules;

import java.math.BigDecimal;

/**
 * Bir ilanın değerlendirmeye giren alanları.
 */
public record ListingData(
        String licenseCode,
        String brand,
        String model,
        int modelYear,
        int mileageKm,
        BigDecimal price) {
}
