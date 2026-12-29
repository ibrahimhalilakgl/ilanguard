package com.ilanguard.e2e;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.ilanguard.e2e.pages.ErrorPage;
import com.ilanguard.e2e.pages.ListingsPage;

/**
 * Senaryo: Kullanıcı var olmayan ya da bozuk bir adrese gider.
 */
class ErrorPagesE2E extends E2ETestBase {

    @Test
    @DisplayName("W2: Olmayan ilanın adresi anlaşılır bir hata sayfası gösterir ve ilanlara dönülebilir")
    void unknownListingShowsNotFoundPage() {
        ErrorPage error = ErrorPage.open(driver(), url("/listings/" + Long.MAX_VALUE));

        assertThat(error.heading()).isEqualTo("Sayfa bulunamadı");
        assertThat(error.browserTitle()).isEqualTo("Bulunamadı – İlanGuard");

        ListingsPage listings = error.backToListings();
        assertThat(listings.browserTitle()).isEqualTo("İlanlar – İlanGuard");
    }

    @Test
    @DisplayName("Sayı olmayan ilan adresi hata sayfası gösterir; uygulama çökmez")
    void malformedListingAddressShowsErrorPage() {
        ErrorPage error = ErrorPage.open(driver(), url("/listings/abc"));

        assertThat(error.heading()).isEqualTo("İstek işlenemedi");
        assertThat(error.goToHome().heading()).isEqualTo("İlanGuard");
    }
}
