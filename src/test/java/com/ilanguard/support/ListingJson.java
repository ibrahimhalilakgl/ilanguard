package com.ilanguard.support;

import java.util.LinkedHashMap;
import java.util.Map;

import tools.jackson.databind.json.JsonMapper;

/**
 * İlan gönderme isteğinin JSON gövdesini kurar. Başlangıç noktası her kuraldan geçen bir ilandır;
 * testler yalnızca sınadıkları alanı değiştirir.
 */
public final class ListingJson {

    /** Örnek verilerdeki 2022 model Renault Clio'nun referans fiyatı (TL). */
    public static final int CLIO_2022_REFERENCE_PRICE = 1_060_000;

    public static final String ACTIVE_LICENSE = "3400123";
    public static final String SUSPENDED_LICENSE = "0100321";
    public static final String CANCELLED_LICENSE = "6100654";

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final Map<String, Object> fields = new LinkedHashMap<>();

    private ListingJson() {
    }

    /**
     * Tüm kurallardan geçen ilan: aktif yetki belgesi, referans fiyatında 2022 model Renault Clio.
     * 60.000 km, kilometre kuralları açısından hem 2026 hem 2027 yılında olağandır.
     */
    public static ListingJson clio() {
        ListingJson listing = new ListingJson();
        listing.fields.put("title", "2022 Renault Clio");
        listing.fields.put("licenseCode", ACTIVE_LICENSE);
        listing.fields.put("brand", "Renault");
        listing.fields.put("model", "Clio");
        listing.fields.put("modelYear", 2022);
        listing.fields.put("mileageKm", 60_000);
        listing.fields.put("price", CLIO_2022_REFERENCE_PRICE);
        return listing;
    }

    public ListingJson with(String field, Object value) {
        fields.put(field, value);
        return this;
    }

    public ListingJson without(String field) {
        fields.remove(field);
        return this;
    }

    public String toJson() {
        return JSON.writeValueAsString(fields);
    }

    @Override
    public String toString() {
        return toJson();
    }
}
