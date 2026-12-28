package com.ilanguard.support;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import org.springframework.test.util.ReflectionTestUtils;

import com.ilanguard.listing.Listing;
import com.ilanguard.rules.Evaluation;
import com.ilanguard.rules.Finding;
import com.ilanguard.rules.ListingData;

/**
 * Veritabanı olmadan, kimliği atanmış ilan nesneleri üretir (web katmanı testleri için).
 */
public final class TestListings {

    public static final Instant CREATED_AT = Instant.parse("2026-12-28T17:15:00Z");

    private TestListings() {
    }

    /** Bulgulara göre durumu belirlenmiş, 500.000 TL'lik 2022 model Renault Clio ilanı. */
    public static Listing listing(long id, Finding... findings) {
        return listing(id, "2022 Renault Clio", findings);
    }

    public static Listing listing(long id, String title, Finding... findings) {
        ListingData data = new ListingData("3400123", "Renault", "Clio", 2022, 60_000, new BigDecimal("500000"));
        Listing listing = new Listing(title, data, Evaluation.of(List.of(findings)), CREATED_AT);
        ReflectionTestUtils.setField(listing, "id", id);
        return listing;
    }
}
