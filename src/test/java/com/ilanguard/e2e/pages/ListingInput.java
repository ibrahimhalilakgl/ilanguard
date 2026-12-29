package com.ilanguard.e2e.pages;

/**
 * Kullanıcının ilan formuna yazdığı değerler; kullanıcı yazdığı için hepsi metindir.
 */
public record ListingInput(
        String title,
        String brand,
        String model,
        String modelYear,
        String mileageKm,
        String price,
        String licenseCode) {

    /**
     * Tüm kurallardan geçen ilan: aktif yetki belgesi, referans fiyatında (1.060.000 TL) 2022 model Renault Clio.
     */
    public static ListingInput clio(String title) {
        return new ListingInput(title, "Renault", "Clio", "2022", "60000", "1060000", "3400123");
    }

    public ListingInput withPrice(String newPrice) {
        return new ListingInput(title, brand, model, modelYear, mileageKm, newPrice, licenseCode);
    }

    public ListingInput withMileageKm(String newMileageKm) {
        return new ListingInput(title, brand, model, modelYear, newMileageKm, price, licenseCode);
    }

    public ListingInput withLicenseCode(String newLicenseCode) {
        return new ListingInput(title, brand, model, modelYear, mileageKm, price, newLicenseCode);
    }
}
