package com.ilanguard.listing;

import java.math.BigDecimal;

import com.ilanguard.rules.ListingData;

/**
 * Yeni bir ilan gönderimi.
 */
public record NewListing(
        String title,
        String licenseCode,
        String brand,
        String model,
        int modelYear,
        int mileageKm,
        BigDecimal price) {

    public ListingData toListingData() {
        return new ListingData(licenseCode, brand, model, modelYear, mileageKm, price);
    }
}
