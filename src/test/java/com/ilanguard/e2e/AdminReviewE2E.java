package com.ilanguard.e2e;

import static com.ilanguard.support.ListingJson.clio;
import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.ilanguard.e2e.pages.AdminPage;
import com.ilanguard.e2e.pages.ListingDetailPage;
import com.ilanguard.e2e.pages.ListingInput;
import com.ilanguard.support.ApiReply;

/**
 * Senaryo: Şüpheli ilan admin kararına düşer; admin onaylar ya da reddeder.
 * Projenin ana akışı budur: ilan oluşturma → anomali uyarısı → admin kararı → yayın.
 */
class AdminReviewE2E extends E2ETestBase {

    @Test
    @DisplayName("Ana akış: şüpheli ilan verilir, admin bulguyu görüp onaylar, ilan yayına girer")
    void adminApprovesSuspiciousListing() {
        String title = uniqueTitle("E2E Onaylanacak");

        // Kullanıcı piyasanın çok altında bir fiyatla ilan verir.
        ListingDetailPage submitted = openListingForm()
                .fill(ListingInput.clio(title).withPrice("500000"))
                .submit();
        assertThat(submitted.status()).isEqualTo("FLAGGED");
        long id = submitted.listingId();

        // Admin ilanı onay bekleyenler arasında, bulgusuyla birlikte görür.
        AdminPage admin = submitted.goToAdmin();
        assertThat(admin.isPending(id)).isTrue();
        assertThat(admin.pendingFindingCodes(id)).containsExactly("PRICE_SUSPICIOUSLY_LOW");
        assertThat(admin.statusOf(id)).isEqualTo("FLAGGED");

        // Admin onaylar.
        admin = admin.approve(id);
        assertThat(admin.flashMessage()).contains("İlan onaylandı.");
        assertThat(admin.flashError()).isEmpty();
        assertThat(admin.isPending(id)).isFalse();
        assertThat(admin.statusOf(id)).isEqualTo("APPROVED");

        // İlan artık yayındadır; ayrıntısında admin kararı ve silinmemiş bulgu görünür.
        ListingDetailPage published = admin.goToListings().openListing(id);
        assertThat(published.title()).isEqualTo(title);
        assertThat(published.status()).isEqualTo("APPROVED");
        assertThat(published.statusLabel()).isEqualTo("Onaylandı");
        assertThat(published.showsAdminDecision()).isTrue();
        assertThat(published.findingCodes()).containsExactly("PRICE_SUSPICIOUSLY_LOW");
    }

    @Test
    @DisplayName("Admin, piyasanın çok üstündeki ilanı reddeder; ilan yayına girmez")
    void adminRejectsSuspiciousListing() {
        ListingDetailPage submitted = openListingForm()
                .fill(ListingInput.clio(uniqueTitle("E2E Reddedilecek")).withPrice("2500000"))
                .submit();
        assertThat(submitted.status()).isEqualTo("FLAGGED");
        assertThat(submitted.findingCodes()).containsExactly("PRICE_SUSPICIOUSLY_HIGH");
        long id = submitted.listingId();

        AdminPage admin = submitted.goToAdmin().reject(id);

        assertThat(admin.flashMessage()).contains("İlan reddedildi.");
        assertThat(admin.isPending(id)).isFalse();
        assertThat(admin.statusOf(id)).isEqualTo("REJECTED");
        assertThat(admin.goToListings().shows(id)).isFalse();

        ListingDetailPage rejected = openListing(id);
        assertThat(rejected.statusLabel()).isEqualTo("Reddedildi");
        assertThat(rejected.showsAdminDecision()).isTrue();
    }

    @Test
    @DisplayName("A2: Başka bir admin karar verdiyse, eski sayfadaki düğme durumu değiştirmez ve uyarı gösterilir")
    void staleAdminPageCannotOverrideADecision() {
        long id = submitListing(clio().with("title", uniqueTitle("E2E İki Admin")).with("price", 500_000)).id();
        AdminPage stalePage = openAdmin();
        assertThat(stalePage.isPending(id)).isTrue();

        // Sayfa açıkken ilan başka bir yerden onaylanır.
        assertThat(post("/api/listings/" + id + "/approve").statusCode()).isEqualTo(200);

        AdminPage afterClick = stalePage.reject(id);

        assertThat(afterClick.flashError()).contains("Bu ilan için karar verilemez; durumu değişmiş olabilir.");
        assertThat(afterClick.flashMessage()).isEmpty();
        assertThat(afterClick.isPending(id)).isFalse();
        assertThat(afterClick.statusOf(id)).isEqualTo("APPROVED");
        assertThat(ApiReply.of(get("/api/listings/" + id)).listingStatus()).isEqualTo("APPROVED");
    }
}
