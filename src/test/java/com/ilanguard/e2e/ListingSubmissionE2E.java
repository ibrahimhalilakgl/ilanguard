package com.ilanguard.e2e;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.ilanguard.e2e.pages.AdminPage;
import com.ilanguard.e2e.pages.ListingDetailPage;
import com.ilanguard.e2e.pages.ListingFormPage;
import com.ilanguard.e2e.pages.ListingInput;
import com.ilanguard.e2e.pages.ListingsPage;

/**
 * Senaryo: Kullanıcı formdan ilan verir ve değerlendirme sonucunu görür.
 * Üç olası sonucun (onay, admin incelemesi, ret) her biri tarayıcıda uçtan uca izlenir.
 */
class ListingSubmissionE2E extends E2ETestBase {

    @Test
    @DisplayName("Kurallara uyan ilan hemen onaylanır ve yayındaki ilanlarda görünür")
    void cleanListingIsApprovedAndPublished() {
        String title = uniqueTitle("E2E Temiz Clio");

        ListingDetailPage result = openHomePage()
                .startNewListing()
                .fill(ListingInput.clio(title))
                .submit();

        assertThat(result.flashMessage()).contains("İlanınız değerlendirildi.");
        assertThat(result.title()).isEqualTo(title);
        assertThat(result.status()).isEqualTo("APPROVED");
        assertThat(result.statusLabel()).isEqualTo("Onaylandı");
        assertThat(result.saysNoFindings()).isTrue();
        assertThat(result.detail("Araç")).isEqualTo("Renault Clio");
        assertThat(result.detail("Kilometre")).isEqualTo("60.000 km");
        assertThat(result.detail("Fiyat")).isEqualTo("1.060.000 TL");
        long id = result.listingId();

        ListingsPage listings = result.goToListings();

        assertThat(listings.shows(id)).isTrue();
        assertThat(listings.cellsOf(id)).containsExactly(title, "Renault Clio", "2022", "60.000 km", "1.060.000 TL");
        assertThat(listings.openListing(id).title()).isEqualTo(title);
    }

    @Test
    @DisplayName("Piyasanın çok altındaki ilan uyarıyla admin onayına düşer ve yayınlanmaz")
    void suspiciouslyCheapListingWaitsForAdmin() {
        ListingDetailPage result = openListingForm()
                .fill(ListingInput.clio(uniqueTitle("E2E Ucuz Clio")).withPrice("500000"))
                .submit();

        assertThat(result.status()).isEqualTo("FLAGGED");
        assertThat(result.statusLabel()).isEqualTo("Admin onayı bekliyor");
        assertThat(result.findingCodes()).containsExactly("PRICE_SUSPICIOUSLY_LOW");
        assertThat(result.findingTexts()).singleElement().asString()
                .contains("Uyarı")
                .contains("Fiyat piyasa ortalamasının %35'inden fazla altında");
        assertThat(result.showsAdminDecision()).isFalse();
        long id = result.listingId();

        assertThat(result.goToListings().shows(id)).isFalse();
        assertThat(openAdmin().isPending(id)).isTrue();
    }

    @Test
    @DisplayName("Askıdaki yetki belgesiyle verilen ilan reddedilir; yayınlanmaz ve admin onayına da düşmez")
    void listingWithSuspendedLicenceIsRejected() {
        ListingDetailPage result = openListingForm()
                .fill(ListingInput.clio(uniqueTitle("E2E Askıdaki Belge")).withLicenseCode("0100321"))
                .submit();

        assertThat(result.status()).isEqualTo("REJECTED");
        assertThat(result.statusLabel()).isEqualTo("Reddedildi");
        assertThat(result.findingCodes()).containsExactly("LICENSE_NOT_ACTIVE");
        assertThat(result.findingTexts()).singleElement().asString()
                .contains("Hata")
                .contains("Yetki belgesi aktif değil");
        long id = result.listingId();

        assertThat(result.goToListings().shows(id)).isFalse();
        AdminPage admin = openAdmin();
        assertThat(admin.isPending(id)).isFalse();
        assertThat(admin.statusOf(id)).isEqualTo("REJECTED");
    }

    @Test
    @DisplayName("Birden çok sorunu olan ilanda bulguların hepsi kullanıcıya gösterilir")
    void everyProblemIsShownToTheUser() {
        ListingDetailPage result = openListingForm()
                .fill(ListingInput.clio(uniqueTitle("E2E Sorunlu İlan"))
                        .withLicenseCode("ABC")
                        .withMileageKm("-5")
                        .withPrice("-1"))
                .submit();

        assertThat(result.status()).isEqualTo("REJECTED");
        assertThat(result.findingCodes())
                .containsExactlyInAnyOrder("LICENSE_INVALID_FORMAT", "MILEAGE_NEGATIVE", "PRICE_NOT_POSITIVE");
    }

    @Test
    @DisplayName("Eksik form hata mesajlarıyla geri gelir, yazılanlar kaybolmaz; düzeltilince ilan kaydedilir")
    void incompleteFormCanBeCorrected() {
        String title = uniqueTitle("E2E Yarım Form");

        ListingFormPage form = openListingForm()
                .type("title", title)
                .type("brand", "Renault")
                .submitExpectingErrors();

        assertThat(form.showsErrorBanner()).isTrue();
        assertThat(form.fieldErrors()).containsExactlyInAnyOrder(
                "Model boş olamaz",
                "Model yılı boş olamaz",
                "Kilometre boş olamaz",
                "Fiyat boş olamaz",
                "Yetki belgesi kodu boş olamaz");
        assertThat(form.valueOf("title")).isEqualTo(title);
        assertThat(form.valueOf("brand")).isEqualTo("Renault");

        ListingDetailPage result = form.fill(ListingInput.clio(title)).submit();

        assertThat(result.title()).isEqualTo(title);
        assertThat(result.status()).isEqualTo("APPROVED");
    }

    @Test
    @DisplayName("Form, referans fiyatı bilinen markaları önerir")
    void formSuggestsKnownBrands() {
        assertThat(openListingForm().brandSuggestions())
                .containsExactly("Fiat", "Renault", "Toyota", "Volkswagen");
    }

    @Test
    @DisplayName("W1: Başlığa yazılan betik çalışmaz; ilan, liste ve admin sayfalarında düz metin olarak görünür")
    void scriptInTitleIsShownAsTextAndNeverRuns() {
        String payload = "<img src=x onerror=\"window.xssRan=1\"><script>window.xssRan=1</script>";
        String title = payload + uniqueTitle("");

        ListingDetailPage result = openListingForm().fill(ListingInput.clio(title)).submit();

        assertThat(result.title()).isEqualTo(title.strip());
        assertThat(executeScript("return window.xssRan")).isNull();
        long id = result.listingId();

        ListingsPage listings = result.goToListings();
        assertThat(listings.cellsOf(id)).first().isEqualTo(title.strip());
        assertThat(executeScript("return window.xssRan")).isNull();

        AdminPage admin = listings.goToAdmin();
        assertThat(admin.listsInAll(id)).isTrue();
        assertThat(executeScript("return window.xssRan")).isNull();
    }
}
