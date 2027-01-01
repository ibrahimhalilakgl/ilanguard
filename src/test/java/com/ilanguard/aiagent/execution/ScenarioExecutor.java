package com.ilanguard.aiagent.execution;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import com.ilanguard.aiagent.scenario.BodyTemplate;
import com.ilanguard.aiagent.scenario.Scenario;
import com.ilanguard.aiagent.scenario.ScenarioStep;
import com.ilanguard.aiagent.scenario.ScenarioValidator;
import com.ilanguard.aiagent.support.Json;

import tools.jackson.databind.JsonNode;

/**
 * Üretilen senaryoları çalışan uygulamaya karşı çalıştırır: her adımı gerçek bir HTTP isteği olarak gönderir,
 * yanıtı {@link StepChecker} ile denetler ve senaryo sürerken uygulamanın yazdığı logları toplar.
 *
 * <p>İstekler yalnızca verilen uygulama adresine gider; senaryodaki adres, doğrulayıcının izin verdiği
 * uygulama içi bir yoldur. Bir adım başarısız olursa senaryonun kalan adımları çalıştırılmaz, çünkü onlar
 * önceki adımın sonucuna dayanır.
 */
public final class ScenarioExecutor {

    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(30);

    private final String baseUrl;
    private final LogSource logs;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();

    /**
     * @param baseUrl uygulamanın adresi (ör. {@code http://localhost:8080})
     */
    public ScenarioExecutor(String baseUrl, LogSource logs) {
        this.baseUrl = baseUrl;
        this.logs = logs;
    }

    public List<ScenarioResult> executeAll(List<Scenario> scenarios) {
        return scenarios.stream().map(this::execute).toList();
    }

    public ScenarioResult execute(Scenario scenario) {
        int logPosition = logs.position();
        long started = System.nanoTime();
        List<StepResult> results = new ArrayList<>();
        String savedId = null;
        for (ScenarioStep step : scenario.steps()) {
            StepResult result = execute(step, savedId);
            if (step.saveId() && result.passed()) {
                savedId = idOf(result.responseBody());
                if (savedId == null) {
                    result = withFailedCheck(result, new StepChecker.Check("ilan kimliği", false,
                            "yanıtta sayısal bir id alanı", "yok"));
                }
            }
            results.add(result);
            if (!result.passed()) {
                break;
            }
        }
        return new ScenarioResult(scenario, List.copyOf(results), logs.since(logPosition), millisSince(started));
    }

    private StepResult execute(ScenarioStep step, String savedId) {
        String path = step.path();
        if (path.contains("{id}")) {
            if (savedId == null) {
                return new StepResult(step, path, null, null, 0, List.of(),
                        "{id} için saklanmış bir ilan kimliği yok");
            }
            path = path.replace("{id}", savedId);
        }

        HttpRequest request;
        try {
            request = request(step, path);
        } catch (IllegalArgumentException e) {
            return new StepResult(step, path, null, null, 0, List.of(), "adres geçersiz: " + e.getMessage());
        }

        long started = System.nanoTime();
        try {
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            return new StepResult(step, path, response.statusCode(), response.body(), millisSince(started),
                    StepChecker.check(step, response.statusCode(), response.body()), null);
        } catch (IOException e) {
            return new StepResult(step, path, null, null, millisSince(started), List.of(),
                    "istek gönderilemedi: " + e.getClass().getSimpleName()
                            + (e.getMessage() == null ? "" : " – " + e.getMessage()));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Senaryo çalıştırma yarıda kesildi.", e);
        }
    }

    /**
     * API adresleri JSON, diğerleri tarayıcı gibi HTML ister; gövde yalnızca ilan gönderme adımında bulunur.
     * Gövdedeki {@code {repeat:X:N}} kalıpları gönderilmeden önce açılır.
     */
    private HttpRequest request(ScenarioStep step, String path) {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(baseUrl + path))
                .timeout(REQUEST_TIMEOUT)
                .header("Accept", path.startsWith("/api/") ? "application/json" : "text/html");
        if (!"POST".equals(step.method())) {
            return builder.GET().build();
        }
        if (ScenarioValidator.CREATE_LISTING_PATH.equals(step.path()) && step.body() != null) {
            return builder.header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(BodyTemplate.expand(step.body()), StandardCharsets.UTF_8))
                    .build();
        }
        return builder.POST(HttpRequest.BodyPublishers.noBody()).build();
    }

    private static String idOf(String body) {
        try {
            JsonNode id = Json.parse(body).path("id");
            return id.isIntegralNumber() ? id.asString() : null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static StepResult withFailedCheck(StepResult result, StepChecker.Check check) {
        List<StepChecker.Check> checks = new ArrayList<>(result.checks());
        checks.add(check);
        return new StepResult(result.step(), result.path(), result.status(), result.responseBody(),
                result.durationMs(), List.copyOf(checks), result.error());
    }

    private static long millisSince(long startedNanos) {
        return (System.nanoTime() - startedNanos) / 1_000_000;
    }
}
