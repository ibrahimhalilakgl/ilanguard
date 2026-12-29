package com.ilanguard.web;

import static com.ilanguard.support.ListingJson.SUSPENDED_LICENSE;
import static com.ilanguard.support.ListingJson.clio;
import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpResponse;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import com.ilanguard.listing.ListingRepository;
import com.ilanguard.support.ApiReply;
import com.ilanguard.support.IntegrationTestBase;

/**
 * Web sayfaları gerçek veritabanıyla: şablonlar, denetleyiciler, servis ve PostgreSQL birlikte.
 * Sayfalar tarayıcı olmadan, HTTP üzerinden istenir; tarayıcıdaki kullanıcı senaryoları E2E testlerindedir.
 */
class WebPagesIT extends IntegrationTestBase {

    @Autowired
    private ListingRepository listings;

    @Test
    @DisplayName("Yayındaki ilanlar sayfası yalnızca onaylı ilanları gösterir; admin sayfası hepsini gösterir")
    void publicListShowsOnlyApprovedListings() {
        String approved = unique("Onaylı");
        String flagged = unique("Şüpheli");
        String rejected = unique("Reddedilen");
        submitListing(clio().with("title", approved));
        submitListing(clio().with("title", flagged).with("price", 500_000));
        submitListing(clio().with("title", rejected).with("licenseCode", SUSPENDED_LICENSE));

        HttpResponse<String> publicList = getPage("/listings");
        HttpResponse<String> admin = getPage("/admin");

        assertThat(publicList.statusCode()).isEqualTo(200);
        assertThat(publicList.body()).contains(approved).doesNotContain(flagged).doesNotContain(rejected);
        assertThat(admin.statusCode()).isEqualTo(200);
        assertThat(admin.body()).contains(approved, flagged, rejected);
    }

    @Test
    @DisplayName("İlan ayrıntısı durumu, bulguları ve biçimlendirilmiş değerleri gösterir")
    void detailPageShowsEvaluation() {
        long id = submitListing(clio().with("price", 500_000).with("mileageKm", 400_000)).id();

        HttpResponse<String> page = getPage("/listings/" + id);

        assertThat(page.statusCode()).isEqualTo(200);
        assertThat(page.body())
                .contains("data-status=\"FLAGGED\"")
                .contains("data-finding=\"PRICE_SUSPICIOUSLY_LOW\"")
                .contains("data-finding=\"MILEAGE_TOO_HIGH_FOR_AGE\"")
                .contains("500.000 TL")
                .contains("400.000 km")
                .doesNotContain("id=\"no-findings\"")
                .doesNotContain("id=\"admin-decision\"");
    }

    @Test
    @DisplayName("W1: Başlıktaki HTML ve betik sayfalarda düz metin olarak gösterilir")
    void userTextIsEscapedOnEveryPage() {
        String marker = unique("xss");
        String title = "<script>alert('" + marker + "')</script><b>kalın</b>";
        long id = submitListing(clio().with("title", title)).id();

        for (String path : new String[] {"/listings/" + id, "/listings", "/admin"}) {
            String html = getPage(path).body();

            assertThat(html).as(path)
                    .contains("&lt;script&gt;alert(&#39;" + marker + "&#39;)&lt;/script&gt;&lt;b&gt;kalın&lt;/b&gt;")
                    .doesNotContain("<script>alert('" + marker);
        }
    }

    @Test
    @DisplayName("W2: Olmayan ilanın sayfası 404, sayı olmayan kimlik 400 hata sayfası döner")
    void unknownListingShowsErrorPage() {
        HttpResponse<String> unknown = getPage("/listings/" + Long.MAX_VALUE);
        HttpResponse<String> notANumber = getPage("/listings/abc");

        assertThat(unknown.statusCode()).isEqualTo(404);
        assertThat(unknown.body()).contains("id=\"error-title\"").contains("Sayfa bulunamadı");
        assertThat(notANumber.statusCode()).isEqualTo(400);
        assertThat(notANumber.body()).contains("id=\"error-status\"");
    }

    @Test
    @DisplayName("G1: Boş form hata mesajlarıyla yeniden gösterilir ve ilan kaydedilmez")
    void emptyFormIsRedisplayedWithErrors() {
        long before = listings.count();

        HttpResponse<String> page = postForm("/listings", Map.of(
                "title", "", "licenseCode", "", "brand", "", "model", "",
                "modelYear", "", "mileageKm", "", "price", ""));

        assertThat(page.statusCode()).isEqualTo(200);
        assertThat(page.body())
                .contains("id=\"form-errors\"")
                .contains("Başlık boş olamaz")
                .contains("Yetki belgesi kodu boş olamaz")
                .contains("Marka boş olamaz")
                .contains("Model boş olamaz")
                .contains("Model yılı boş olamaz")
                .contains("Kilometre boş olamaz")
                .contains("Fiyat boş olamaz");
        assertThat(listings.count()).isEqualTo(before);
    }

    @Test
    @DisplayName("G3–G4: Sayı olmayan değerler Türkçe mesajla raporlanır; girilen diğer değerler formda kalır")
    void nonNumericValuesAreReportedAndInputIsKept() {
        long before = listings.count();
        String title = unique("Yarım kalan ilan");
        Map<String, String> form = validForm(title);
        form.put("modelYear", "iki bin yirmi iki");
        form.put("price", "pazarlık payı var");

        HttpResponse<String> page = postForm("/listings", form);

        assertThat(page.statusCode()).isEqualTo(200);
        assertThat(page.body())
                .contains("Geçerli bir tam sayı girin")
                .contains("Geçerli bir sayı girin")
                .contains("value=\"" + title + "\"")
                .contains("value=\"60000\"");
        assertThat(listings.count()).isEqualTo(before);
    }

    @Test
    @DisplayName("Form, iş kuralını ihlal eden ilanı da kaydeder ve reddedilmiş olarak gösterir")
    void formStoresRejectedListing() {
        Map<String, String> form = validForm(unique("Askıdaki belge"));
        form.put("licenseCode", SUSPENDED_LICENSE);

        HttpResponse<String> submitted = postForm("/listings", form);

        assertThat(submitted.statusCode()).isEqualTo(302);
        HttpResponse<String> result = getPage(pathOf(submitted.headers().firstValue("Location").orElseThrow()));
        assertThat(result.body())
                .contains("data-status=\"REJECTED\"")
                .contains("data-finding=\"LICENSE_NOT_ACTIVE\"");
    }

    @Test
    @DisplayName("A1: Admin formu şüpheli ilanı onaylar; ilan yayındaki ilanlara geçer")
    void adminFormApprovesFlaggedListing() {
        String title = unique("Onay bekleyen");
        long id = submitListing(clio().with("title", title).with("price", 500_000)).id();
        assertThat(getPage("/listings").body()).doesNotContain(title);

        HttpResponse<String> decision = postForm("/admin/listings/" + id + "/approve", Map.of());

        assertThat(decision.statusCode()).isEqualTo(302);
        assertThat(pathOf(decision.headers().firstValue("Location").orElseThrow())).isEqualTo("/admin");
        assertThat(ApiReply.of(get("/api/listings/" + id)).listingStatus()).isEqualTo("APPROVED");
        assertThat(getPage("/listings").body()).contains(title);
        assertThat(getPage("/listings/" + id).body())
                .contains("data-status=\"APPROVED\"")
                .contains("id=\"admin-decision\"")
                .contains("data-finding=\"PRICE_SUSPICIOUSLY_LOW\"");
    }

    @Test
    @DisplayName("A1–A2: Admin formu şüpheli ilanı reddeder; ikinci karar durumu değiştirmez")
    void adminFormRejectsFlaggedListingOnlyOnce() {
        String title = unique("Reddedilecek");
        long id = submitListing(clio().with("title", title).with("price", 2_500_000)).id();

        HttpResponse<String> rejected = postForm("/admin/listings/" + id + "/reject", Map.of());
        HttpResponse<String> approvedAfterwards = postForm("/admin/listings/" + id + "/approve", Map.of());

        assertThat(rejected.statusCode()).isEqualTo(302);
        assertThat(approvedAfterwards.statusCode()).isEqualTo(302);
        assertThat(ApiReply.of(get("/api/listings/" + id)).listingStatus()).isEqualTo("REJECTED");
        assertThat(getPage("/listings").body()).doesNotContain(title);
    }

    @Test
    @DisplayName("Olmayan ilan için admin kararı 404 döner")
    void adminDecisionOnUnknownListingIsNotFound() {
        HttpResponse<String> decision = postForm("/admin/listings/" + Long.MAX_VALUE + "/approve", Map.of());

        assertThat(decision.statusCode()).isEqualTo(404);
    }

    private static Map<String, String> validForm(String title) {
        Map<String, String> form = new LinkedHashMap<>();
        form.put("title", title);
        form.put("licenseCode", "3400123");
        form.put("brand", "Renault");
        form.put("model", "Clio");
        form.put("modelYear", "2022");
        form.put("mileageKm", "60000");
        form.put("price", "1060000");
        return form;
    }

    /** Aynı veritabanını paylaşan diğer testlerin kayıtlarıyla karışmayan bir metin üretir. */
    private static String unique(String prefix) {
        return prefix + " " + UUID.randomUUID().toString().substring(0, 8);
    }

    /** Yönlendirme adresinden (tam adres de olabilir) yalnızca yolu alır. */
    private static String pathOf(String location) {
        return location.startsWith("http") ? java.net.URI.create(location).getPath() : location;
    }
}
