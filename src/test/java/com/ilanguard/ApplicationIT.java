package com.ilanguard;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpResponse;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.ilanguard.support.ApiReply;
import com.ilanguard.support.IntegrationTestBase;

/**
 * Uygulamayı gerçek bir web sunucusu ve veritabanıyla ayağa kaldırır, HTTP üzerinden doğrular.
 */
class ApplicationIT extends IntegrationTestBase {

    @Test
    @DisplayName("Ana sayfa 200 döner ve uygulama başlığını içerir")
    void homePageIsServed() {
        HttpResponse<String> response = get("/");

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).contains("İlanGuard");
    }

    @Test
    @DisplayName("Sağlık ucu veritabanı bağlıyken UP döner")
    void healthEndpointReportsUp() {
        HttpResponse<String> response = get("/actuator/health");

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).contains("\"status\":\"UP\"");
    }

    @Test
    @DisplayName("Sürüm ucu uygulamanın sürümünü ve üretildiği commit'i bildirir")
    void infoEndpointReportsVersionAndCommit() {
        ApiReply info = ApiReply.of(get("/actuator/info"));

        assertThat(info.status()).isEqualTo(200);
        assertThat(info.text("$.app.version")).matches("\\d+\\.\\d+\\.\\d+.*");
        // Commit, Docker imajı oluşturulurken verilir; imaj dışında çalışırken "local" görünür.
        assertThat(info.text("$.app.commit")).isEqualTo(System.getenv().getOrDefault("APP_COMMIT", "local"));
    }

    @Test
    @DisplayName("Web formu ilanı kaydeder ve oturum kimliği içermeyen sonuç sayfasına yönlendirir")
    void formSubmissionRedirectsToResultPage() {
        HttpResponse<String> submitted = postForm("/listings", Map.of(
                "title", "Şüpheli fiyatlı Egea",
                "licenseCode", "3400123",
                "brand", "Fiat",
                "model", "Egea",
                "modelYear", "2022",
                "mileageKm", "60000",
                "price", "2500000"));

        assertThat(submitted.statusCode()).isEqualTo(302);
        String location = submitted.headers().firstValue("Location").orElseThrow();
        assertThat(location).matches(".*/listings/\\d+$");

        HttpResponse<String> result = get(location.substring(location.indexOf("/listings/")));
        assertThat(result.statusCode()).isEqualTo(200);
        assertThat(result.body())
                .contains("Şüpheli fiyatlı Egea")
                .contains("data-status=\"FLAGGED\"")
                .contains("data-finding=\"PRICE_SUSPICIOUSLY_HIGH\"");
    }
}
