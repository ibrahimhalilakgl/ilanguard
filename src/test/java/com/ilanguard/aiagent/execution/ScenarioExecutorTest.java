package com.ilanguard.aiagent.execution;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import com.ilanguard.aiagent.scenario.Scenario;
import com.ilanguard.aiagent.scenario.ScenarioStep;
import com.sun.net.httpserver.HttpServer;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Çalıştırıcı, uygulamayı taklit eden yerel bir HTTP sunucusuna karşı sınanır. Sunucu sıraya konan yanıtları
 * döner, gelen istekleri kaydeder ve istenirse yanıtla birlikte bir log kaydı "yazar".
 */
@DisplayName("Senaryo çalıştırıcısı")
class ScenarioExecutorTest {

    private record Canned(int status, String body, LogEvent log) {
    }

    private record Received(String method, String target, String accept, String contentType, String body) {
    }

    /** Sahte log kaynağı: sunucunun "yazdığı" kayıtları tutar. */
    private static final class FakeLogs implements LogSource {
        private final List<LogEvent> events = new CopyOnWriteArrayList<>();

        @Override
        public int position() {
            return events.size();
        }

        @Override
        public List<LogEvent> since(int position) {
            return List.copyOf(events.subList(position, events.size()));
        }
    }

    private final Deque<Canned> responses = new ArrayDeque<>();
    private final List<Received> requests = new CopyOnWriteArrayList<>();
    private final FakeLogs logs = new FakeLogs();
    private HttpServer server;
    private ScenarioExecutor executor;

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            requests.add(new Received(exchange.getRequestMethod(), exchange.getRequestURI().toString(),
                    exchange.getRequestHeaders().getFirst("Accept"),
                    exchange.getRequestHeaders().getFirst("Content-Type"),
                    new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)));
            Canned canned = responses.isEmpty() ? new Canned(404, "{}", null) : responses.poll();
            if (canned.log() != null) {
                logs.events.add(canned.log());
            }
            byte[] bytes = canned.body().getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(canned.status(), bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.start();
        executor = new ScenarioExecutor("http://127.0.0.1:" + server.getAddress().getPort(), logs);
    }

    @AfterEach
    void stopServer() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    @DisplayName("Çok adımlı senaryo: ilan gönderilir, kimliği saklanır ve sonraki adımların adresine konur")
    void runsStepsInOrderAndSubstitutesTheSavedId() {
        responses.add(ok(201, "{\"id\": 42, \"status\": \"FLAGGED\", \"findings\": []}"));
        responses.add(ok(200, "{\"id\": 42, \"status\": \"APPROVED\", \"findings\": []}"));
        responses.add(ok(200, "<html>Clio</html>"));
        Scenario scenario = scenario(
                post("/api/listings", "{\"title\": \"Clio\"}", true, 201, "FLAGGED"),
                post("/api/listings/{id}/approve", null, false, 200, "APPROVED"),
                get("/listings/{id}", 200));

        ScenarioResult result = executor.execute(scenario);

        assertThat(result.passed()).isTrue();
        assertThat(result.failedStepNumber()).isZero();
        assertThat(result.steps()).extracting(StepResult::path)
                .containsExactly("/api/listings", "/api/listings/42/approve", "/listings/42");
        assertThat(requests).containsExactly(
                new Received("POST", "/api/listings", "application/json", "application/json", "{\"title\": \"Clio\"}"),
                new Received("POST", "/api/listings/42/approve", "application/json", null, ""),
                new Received("GET", "/listings/42", "text/html", null, ""));
    }

    @Test
    @DisplayName("Beklenti karşılanmazsa senaryo başarısız olur ve kalan adımlar çalıştırılmaz")
    void stopsAtTheFirstFailedStep() {
        responses.add(ok(201, "{\"id\": 1, \"status\": \"APPROVED\", \"findings\": []}"));
        Scenario scenario = scenario(
                post("/api/listings", "{}", true, 201, "FLAGGED"),
                post("/api/listings/{id}/approve", null, false, 200, "APPROVED"));

        ScenarioResult result = executor.execute(scenario);

        assertThat(result.passed()).isFalse();
        assertThat(result.expectationsMet()).isFalse();
        assertThat(result.definiteDefect()).isFalse();
        assertThat(result.failedStepNumber()).isEqualTo(1);
        assertThat(result.steps()).hasSize(1);
        assertThat(result.steps().getFirst().failedChecks())
                .containsExactly(new StepChecker.Check("ilan durumu", false, "FLAGGED", "APPROVED"));
        assertThat(requests).hasSize(1);
    }

    @Test
    @DisplayName("5xx yanıtı kesin bulgudur; senaryo durum kodu beklemese de başarısız olur")
    void serverErrorIsADefiniteDefect() {
        responses.add(ok(500, "{\"status\": 500, \"error\": \"Internal Server Error\"}"));
        Scenario scenario = scenario(post("/api/listings", "{}", false, null, null));

        ScenarioResult result = executor.execute(scenario);

        assertThat(result.passed()).isFalse();
        assertThat(result.serverError()).isTrue();
        assertThat(result.definiteDefect()).isTrue();
    }

    @Test
    @DisplayName("Senaryo sırasında yazılan loglar toplanır; beklentiler karşılansa da logdaki hata kesin bulgudur")
    void errorLogDuringAPassingScenarioIsADefiniteDefect() {
        logs.events.add(event("INFO", "önceki senaryodan kalan kayıt"));
        responses.add(new Canned(201, "{\"id\": 5, \"status\": \"APPROVED\", \"findings\": []}",
                event("ERROR", "Bildirim gönderilemedi")));
        Scenario scenario = scenario(post("/api/listings", "{}", false, 201, "APPROVED"));

        ScenarioResult result = executor.execute(scenario);

        assertThat(result.expectationsMet()).isTrue();
        assertThat(result.logs()).extracting(LogEvent::message).containsExactly("Bildirim gönderilemedi");
        assertThat(result.errorLogs()).hasSize(1);
        assertThat(result.definiteDefect()).isTrue();
        assertThat(result.passed()).isFalse();
    }

    @Test
    @DisplayName("Kimlik saklanacak yanıtta id yoksa adım başarısız olur")
    void missingIdFailsTheStep() {
        responses.add(ok(201, "{\"status\": \"APPROVED\", \"findings\": []}"));
        Scenario scenario = scenario(
                post("/api/listings", "{}", true, 201, null), get("/api/listings/{id}", 200));

        ScenarioResult result = executor.execute(scenario);

        assertThat(result.passed()).isFalse();
        assertThat(result.steps().getFirst().failedChecks()).extracting(StepChecker.Check::name)
                .containsExactly("ilan kimliği");
        assertThat(requests).hasSize(1);
    }

    @Test
    @DisplayName("Gövde olduğu gibi gönderilir: bozuk JSON ve boş gövde de")
    void sendsTheBodyVerbatim() {
        responses.add(ok(400, "{\"error\": \"MALFORMED_REQUEST\"}"));
        responses.add(ok(400, "{\"error\": \"MALFORMED_REQUEST\"}"));

        executor.execute(scenario(post("/api/listings", "{\"title\": ", false, 400, null)));
        executor.execute(scenario(post("/api/listings", "", false, 400, null)));

        assertThat(requests).extracting(Received::body).containsExactly("{\"title\": ", "");
        assertThat(requests).extracting(Received::contentType).containsOnly("application/json");
    }

    @Test
    @DisplayName("Gövdedeki yineleme kalıbı gönderilmeden önce açılır")
    void expandsRepeatPlaceholdersBeforeSending() {
        responses.add(ok(400, "{\"error\": \"VALIDATION_FAILED\"}"));

        ScenarioResult result = executor.execute(
                scenario(post("/api/listings", "{\"title\": \"{repeat:A:121}\"}", false, 400, null)));

        assertThat(result.passed()).isTrue();
        assertThat(requests.getFirst().body()).isEqualTo("{\"title\": \"" + "A".repeat(121) + "\"}");
        assertThat(result.steps().getFirst().step().body()).isEqualTo("{\"title\": \"{repeat:A:121}\"}");
    }

    @Test
    @DisplayName("Uygulamaya ulaşılamazsa senaryo hata fırlatmaz; nedeniyle birlikte başarısız olur")
    void unreachableApplicationFailsTheScenario() {
        server.stop(0);
        server = null;

        ScenarioResult result = executor.execute(scenario(get("/api/listings", 200)));

        assertThat(result.passed()).isFalse();
        assertThat(result.steps().getFirst().error()).startsWith("istek gönderilemedi");
        assertThat(result.steps().getFirst().status()).isNull();
    }

    @Test
    @DisplayName("Senaryolar sırayla çalıştırılır; her biri kendi loglarını alır")
    void executesAllScenariosWithSeparateLogs() {
        responses.add(new Canned(200, "[]", event("WARN", "birinci")));
        responses.add(new Canned(200, "[]", event("WARN", "ikinci")));

        List<ScenarioResult> results = executor.executeAll(
                List.of(scenario(get("/api/listings", 200)), scenario(get("/api/reference-prices", 200))));

        assertThat(results).allMatch(ScenarioResult::passed);
        assertThat(results.get(0).logs()).extracting(LogEvent::message).containsExactly("birinci");
        assertThat(results.get(1).logs()).extracting(LogEvent::message).containsExactly("ikinci");
    }

    private static Canned ok(int status, String body) {
        return new Canned(status, body, null);
    }

    private static LogEvent event(String level, String message) {
        return new LogEvent(Instant.parse("2027-01-01T10:00:00Z"), level, "com.ilanguard.Ornek", message, null);
    }

    private static Scenario scenario(ScenarioStep... steps) {
        return new Scenario("S-X-01", "D3", "Örnek senaryo", "STATE", List.of(steps));
    }

    private static ScenarioStep post(String path, String body, boolean saveId, Integer status, String listingStatus) {
        return new ScenarioStep("adım", "POST", path, body, saveId, status, listingStatus, List.of(), List.of(), null,
                List.of(), List.of());
    }

    private static ScenarioStep get(String path, Integer status) {
        return new ScenarioStep("adım", "GET", path, null, false, status, null, List.of(), List.of(), null, List.of(),
                List.of());
    }
}
