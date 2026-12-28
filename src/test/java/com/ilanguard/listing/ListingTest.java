package com.ilanguard.listing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.ilanguard.rules.Evaluation;
import com.ilanguard.rules.Finding;
import com.ilanguard.rules.ListingData;
import com.ilanguard.rules.ListingStatus;

class ListingTest {

    private static final Instant CREATED = Instant.parse("2026-12-27T15:00:00Z");
    private static final Instant REVIEWED = Instant.parse("2026-12-27T16:30:00Z");

    @Test
    @DisplayName("İlan, değerlendirme sonucundaki durum ve bulgularla oluşturulur")
    void takesStatusAndFindingsFromEvaluation() {
        Listing listing = listingWith(Finding.PRICE_SUSPICIOUSLY_LOW, Finding.MILEAGE_TOO_HIGH_FOR_AGE);

        assertThat(listing.getStatus()).isEqualTo(ListingStatus.FLAGGED);
        assertThat(listing.getFindings())
                .containsExactly(Finding.MILEAGE_TOO_HIGH_FOR_AGE, Finding.PRICE_SUSPICIOUSLY_LOW);
        assertThat(listing.getCreatedAt()).isEqualTo(CREATED);
        assertThat(listing.isReviewedByAdmin()).isFalse();
    }

    @Test
    @DisplayName("Metin alanlarının başındaki ve sonundaki boşluklar atılır")
    void stripsTextFields() {
        ListingData data = new ListingData(" 3400123 ", " Renault ", " Clio ", 2022, 60_000, new BigDecimal("1060000"));

        Listing listing = new Listing("  Temiz Clio  ", data, Evaluation.of(List.of()), CREATED);

        assertThat(listing.getTitle()).isEqualTo("Temiz Clio");
        assertThat(listing.getBrand()).isEqualTo("Renault");
        assertThat(listing.getModel()).isEqualTo("Clio");
        assertThat(listing.getLicenseCode()).isEqualTo("3400123");
    }

    @Test
    @DisplayName("Fiyat kuruş hassasiyetine getirilir")
    void priceIsKeptWithTwoDecimals() {
        ListingData whole = new ListingData("3400123", "Renault", "Clio", 2022, 60_000, new BigDecimal("1060000"));
        ListingData fine = new ListingData("3400123", "Renault", "Clio", 2022, 60_000, new BigDecimal("649999.995"));

        assertThat(new Listing("Clio", whole, Evaluation.of(List.of()), CREATED).getPrice())
                .isEqualTo(new BigDecimal("1060000.00"));
        assertThat(new Listing("Clio", fine, Evaluation.of(List.of()), CREATED).getPrice())
                .isEqualTo(new BigDecimal("650000.00"));
    }

    @Test
    @DisplayName("A1: Şüpheli ilan onaylanabilir; bulgular korunur ve karar zamanı kaydedilir")
    void flaggedListingCanBeApproved() {
        Listing listing = listingWith(Finding.PRICE_SUSPICIOUSLY_LOW);

        listing.approve(REVIEWED);

        assertThat(listing.getStatus()).isEqualTo(ListingStatus.APPROVED);
        assertThat(listing.getFindings()).containsExactly(Finding.PRICE_SUSPICIOUSLY_LOW);
        assertThat(listing.getReviewedAt()).isEqualTo(REVIEWED);
        assertThat(listing.isReviewedByAdmin()).isTrue();
    }

    @Test
    @DisplayName("A1: Şüpheli ilan reddedilebilir")
    void flaggedListingCanBeRejected() {
        Listing listing = listingWith(Finding.NO_REFERENCE_PRICE);

        listing.reject(REVIEWED);

        assertThat(listing.getStatus()).isEqualTo(ListingStatus.REJECTED);
        assertThat(listing.getReviewedAt()).isEqualTo(REVIEWED);
    }

    @Test
    @DisplayName("A2: Onaylanmış ilan için karar verilemez")
    void approvedListingCannotBeReviewed() {
        Listing listing = listingWith();

        assertThatThrownBy(() -> listing.reject(REVIEWED)).isInstanceOf(ListingNotReviewableException.class);
        assertThatThrownBy(() -> listing.approve(REVIEWED)).isInstanceOf(ListingNotReviewableException.class);
        assertThat(listing.getStatus()).isEqualTo(ListingStatus.APPROVED);
        assertThat(listing.isReviewedByAdmin()).isFalse();
    }

    @Test
    @DisplayName("A2: Reddedilmiş ilan için karar verilemez")
    void rejectedListingCannotBeReviewed() {
        Listing listing = listingWith(Finding.LICENSE_NOT_ACTIVE);

        assertThatThrownBy(() -> listing.approve(REVIEWED)).isInstanceOf(ListingNotReviewableException.class);
        assertThat(listing.getStatus()).isEqualTo(ListingStatus.REJECTED);
    }

    @Test
    @DisplayName("A2: Admin kararından sonra ikinci bir karar verilemez")
    void decisionIsFinal() {
        Listing listing = listingWith(Finding.PRICE_SUSPICIOUSLY_HIGH);
        listing.reject(REVIEWED);

        assertThatThrownBy(() -> listing.approve(REVIEWED.plusSeconds(60)))
                .isInstanceOf(ListingNotReviewableException.class);
        assertThat(listing.getStatus()).isEqualTo(ListingStatus.REJECTED);
        assertThat(listing.getReviewedAt()).isEqualTo(REVIEWED);
    }

    private static Listing listingWith(Finding... findings) {
        ListingData data = new ListingData("3400123", "Renault", "Clio", 2022, 60_000, new BigDecimal("1060000"));
        return new Listing("Temiz Clio", data, Evaluation.of(List.of(findings)), CREATED);
    }
}
