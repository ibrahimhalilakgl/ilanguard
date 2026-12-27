package com.ilanguard.listing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import com.ilanguard.reference.LicenseRecordRepository;
import com.ilanguard.reference.ReferencePriceRepository;
import com.ilanguard.rules.Finding;
import com.ilanguard.rules.ListingStatus;
import com.ilanguard.support.IntegrationTestBase;

/**
 * Servis, kurallar ve gerçek PostgreSQL birlikte: Flyway şeması, örnek veriler ve JPA eşlemeleri doğrulanır.
 * Örnek verilerdeki 2022 model Renault Clio'nun referans fiyatı 1.060.000 TL'dir.
 */
class ListingServiceIT extends IntegrationTestBase {

    private static final String ACTIVE_LICENSE = "3400123";
    private static final String SUSPENDED_LICENSE = "0100321";

    @Autowired
    private ListingService service;

    @Autowired
    private ListingRepository listings;

    @Autowired
    private LicenseRecordRepository licenses;

    @Autowired
    private ReferencePriceRepository referencePrices;

    @Test
    @DisplayName("Flyway örnek verileri yükler")
    void seedDataIsLoaded() {
        assertThat(licenses.count()).isEqualTo(5);
        assertThat(referencePrices.count()).isEqualTo(24);
    }

    @Test
    @DisplayName("Kurallardan geçen ilan onaylı olarak kaydedilir ve veritabanından aynen okunur")
    void cleanListingIsStoredAsApproved() {
        Listing saved = service.submit(clio(ACTIVE_LICENSE, "1060000"));

        assertThat(saved.getId()).isNotNull();
        Listing reloaded = listings.findById(saved.getId()).orElseThrow();
        assertThat(reloaded.getStatus()).isEqualTo(ListingStatus.APPROVED);
        assertThat(reloaded.getFindings()).isEmpty();
        assertThat(reloaded.getTitle()).isEqualTo("2022 Renault Clio");
        assertThat(reloaded.getPrice()).isEqualByComparingTo("1060000");
        assertThat(reloaded.getModelYear()).isEqualTo(2022);
        assertThat(reloaded.getMileageKm()).isEqualTo(60_000);
        assertThat(reloaded.getCreatedAt()).isEqualTo(saved.getCreatedAt());
        assertThat(reloaded.getReviewedAt()).isNull();
    }

    @Test
    @DisplayName("Referans fiyat aranırken marka ve modelde büyük/küçük harf ayrımı yapılmaz")
    void referencePriceLookupIgnoresCase() {
        NewListing request = new NewListing(
                "clio", ACTIVE_LICENSE, "RENAULT", "clio", 2022, 60_000, new BigDecimal("1060000"));

        assertThat(service.submit(request).getStatus()).isEqualTo(ListingStatus.APPROVED);
    }

    @Test
    @DisplayName("Piyasanın çok altındaki ilan şüpheli kaydedilir; admin onayı kalıcıdır ve bulguyu silmez")
    void flaggedListingCanBeApprovedByAdmin() {
        Listing flagged = service.submit(clio(ACTIVE_LICENSE, "500000"));
        assertThat(flagged.getStatus()).isEqualTo(ListingStatus.FLAGGED);
        assertThat(flagged.getFindings()).containsExactly(Finding.PRICE_SUSPICIOUSLY_LOW);

        service.approve(flagged.getId());

        Listing reloaded = listings.findById(flagged.getId()).orElseThrow();
        assertThat(reloaded.getStatus()).isEqualTo(ListingStatus.APPROVED);
        assertThat(reloaded.getFindings()).containsExactly(Finding.PRICE_SUSPICIOUSLY_LOW);
        assertThat(reloaded.getReviewedAt()).isNotNull();
    }

    @Test
    @DisplayName("Şüpheli ilan admin tarafından reddedilebilir")
    void flaggedListingCanBeRejectedByAdmin() {
        Listing flagged = service.submit(clio(ACTIVE_LICENSE, "2500000"));
        assertThat(flagged.getFindings()).containsExactly(Finding.PRICE_SUSPICIOUSLY_HIGH);

        service.reject(flagged.getId());

        assertThat(listings.findById(flagged.getId()).orElseThrow().getStatus()).isEqualTo(ListingStatus.REJECTED);
    }

    @Test
    @DisplayName("Askıdaki yetki belgesiyle gelen ilan reddedilmiş kaydedilir ve sonradan onaylanamaz")
    void rejectedListingIsStoredAndCannotBeApproved() {
        Listing rejected = service.submit(clio(SUSPENDED_LICENSE, "1060000"));

        assertThat(rejected.getStatus()).isEqualTo(ListingStatus.REJECTED);
        assertThat(rejected.getFindings()).containsExactly(Finding.LICENSE_NOT_ACTIVE);
        assertThatThrownBy(() -> service.approve(rejected.getId()))
                .isInstanceOf(ListingNotReviewableException.class);
        assertThat(listings.findById(rejected.getId()).orElseThrow().getStatus()).isEqualTo(ListingStatus.REJECTED);
    }

    @Test
    @DisplayName("Kayıtlarda olmayan yetki belgesi ilanı reddettirir")
    void unknownLicenseIsRejected() {
        Listing rejected = service.submit(clio("0600999", "1060000"));

        assertThat(rejected.getFindings()).containsExactly(Finding.LICENSE_NOT_FOUND);
    }

    @Test
    @DisplayName("Duruma göre listeleme yalnızca o durumdaki ilanları döner")
    void findsListingsByStatus() {
        Listing flagged = service.submit(clio(ACTIVE_LICENSE, "500000"));
        Listing approved = service.submit(clio(ACTIVE_LICENSE, "1060000"));

        assertThat(service.findByStatus(ListingStatus.FLAGGED))
                .extracting(Listing::getId)
                .contains(flagged.getId())
                .doesNotContain(approved.getId());
        assertThat(service.findAll())
                .extracting(Listing::getId)
                .contains(flagged.getId(), approved.getId());
    }

    @Test
    @DisplayName("Olmayan ilan istendiğinde hata verilir")
    void unknownListingIsReported() {
        assertThatThrownBy(() -> service.get(Long.MAX_VALUE)).isInstanceOf(ListingNotFoundException.class);
        assertThatThrownBy(() -> service.approve(Long.MAX_VALUE)).isInstanceOf(ListingNotFoundException.class);
    }

    /** 2022 model, 60.000 km: kilometre kuralları hem 2026 hem 2027 için temiz kalır. */
    private static NewListing clio(String licenseCode, String price) {
        return new NewListing(
                "2022 Renault Clio", licenseCode, "Renault", "Clio", 2022, 60_000, new BigDecimal(price));
    }
}
