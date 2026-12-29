package com.ilanguard.e2e;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.ilanguard.e2e.pages.AdminPage;
import com.ilanguard.e2e.pages.HomePage;
import com.ilanguard.e2e.pages.ListingFormPage;
import com.ilanguard.e2e.pages.ListingsPage;

/**
 * Senaryo: Ziyaretçi siteyi açar ve menüyle sayfalar arasında gezer.
 */
class HomePageE2E extends E2ETestBase {

    @Test
    @DisplayName("Ana sayfa tarayıcıda açılır ve üç kuralı tanıtır")
    void homePageShowsTitleAndRules() {
        HomePage home = openHomePage();

        assertThat(home.browserTitle()).isEqualTo("İlanGuard");
        assertThat(home.heading()).isEqualTo("İlanGuard");
        assertThat(home.ruleTitles())
                .containsExactly("Yetki belgesi kontrolü", "Fiyat anomali tespiti", "Veri tutarlılığı");
    }

    @Test
    @DisplayName("Ziyaretçi üst menüyle tüm ekranlara ulaşır ve ana sayfaya döner")
    void visitorNavigatesThroughTheMenu() {
        HomePage home = openHomePage();

        ListingsPage listings = home.goToListings();
        assertThat(listings.browserTitle()).isEqualTo("İlanlar – İlanGuard");

        ListingFormPage form = listings.goToNewListing();
        assertThat(form.browserTitle()).isEqualTo("İlan Ver – İlanGuard");

        AdminPage admin = form.goToAdmin();
        assertThat(admin.browserTitle()).isEqualTo("Admin – İlanGuard");

        assertThat(admin.goToHome().heading()).isEqualTo("İlanGuard");
    }
}
