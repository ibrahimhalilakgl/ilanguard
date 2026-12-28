package com.ilanguard;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.stream.Collectors;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.ilanguard.support.IntegrationTestBase;

/**
 * Uygulamayı gerçek bir web sunucusu ve veritabanıyla ayağa kaldırır, HTTP üzerinden doğrular.
 */
class ApplicationIT extends IntegrationTestBase {

    /** Yönlendirmeleri izlemez; yönlendirme yanıtının kendisi doğrulanabilsin. */
    private final HttpClient http = HttpClient.newHttpClient();

    @Test
    @DisplayName("Ana sayfa 200 döner ve uygulama başlığını içerir")
    void homePageIsServed() throws Exception {
        HttpResponse<String> response = get("/");

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).contains("İlanGuard");
    }

    @Test
    @DisplayName("Sağlık ucu veritabanı bağlıyken UP döner")
    void healthEndpointReportsUp() throws Exception {
        HttpResponse<String> response = get("/actuator/health");

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).contains("\"status\":\"UP\"");
    }

    @Test
    @DisplayName("Web formu ilanı kaydeder ve oturum kimliği içermeyen sonuç sayfasına yönlendirir")
    void formSubmissionRedirectsToResultPage() throws Exception {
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

    private HttpResponse<String> get(String path) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create(url(path))).GET().build();
        return http.send(request, HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> postForm(String path, Map<String, String> fields) throws Exception {
        String body = fields.entrySet().stream()
                .map(field -> encode(field.getKey()) + "=" + encode(field.getValue()))
                .collect(Collectors.joining("&"));
        HttpRequest request = HttpRequest.newBuilder(URI.create(url(path)))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();
        return http.send(request, HttpResponse.BodyHandlers.ofString());
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }
}
