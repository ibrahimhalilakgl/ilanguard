package com.ilanguard.aiagent.llm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

import com.ilanguard.aiagent.support.Json;
import com.sun.net.httpserver.HttpServer;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import tools.jackson.databind.JsonNode;

/**
 * İstemci, Gemini API'yi taklit eden yerel bir HTTP sunucusuna karşı sınanır; gerçek servise istek gitmez.
 * Sunucu, sıraya konan yanıtları sırayla döner ve gelen istekleri kaydeder.
 */
@DisplayName("Gemini istemcisi")
class GeminiClientTest {

    private static final String API_KEY = "test-anahtari-123";

    private record Canned(int status, String body) {
    }

    private record Received(String path, String apiKeyHeader, String body) {
    }

    private final Deque<Canned> responses = new ArrayDeque<>();
    private final List<Received> requests = new ArrayList<>();
    private final List<Duration> sleeps = new ArrayList<>();
    private final List<String> log = new ArrayList<>();
    private HttpServer server;

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            requests.add(new Received(exchange.getRequestURI().getPath(),
                    exchange.getRequestHeaders().getFirst("x-goog-api-key"), body));
            Canned canned = responses.isEmpty() ? new Canned(500, "{}") : responses.poll();
            byte[] bytes = canned.body().getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(canned.status(), bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.start();
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
    }

    @Test
    @DisplayName("Başarılı yanıtın metni, modeli ve token sayıları okunur; akıl yürütme parçaları metne katılmaz")
    void readsTextAndUsageFromSuccessfulReply() {
        responses.add(new Canned(200, """
                {"candidates": [{"content": {"parts": [
                    {"text": "düşünüyorum…", "thought": true},
                    {"text": "{\\"a\\":"}, {"text": "1}"}]}, "finishReason": "STOP"}],
                 "usageMetadata": {"promptTokenCount": 120, "candidatesTokenCount": 30, "thoughtsTokenCount": 400},
                 "modelVersion": "model-a-001"}"""));

        LlmReply reply = client("model-a").generate(request());

        assertThat(reply.text()).isEqualTo("{\"a\":1}");
        assertThat(reply.model()).isEqualTo("model-a-001");
        assertThat(reply.promptTokens()).isEqualTo(120);
        assertThat(reply.outputTokens()).isEqualTo(30);
        assertThat(reply.thinkingTokens()).isEqualTo(400);
    }

    @Test
    @DisplayName("İstek doğru adrese gider; anahtar başlıkta, sistem talimatı, görev ve yanıt şeması gövdededir")
    void sendsKeyInHeaderAndPromptWithSchemaInBody() {
        responses.add(ok("{}"));

        client("model-a").generate(request());

        Received sent = requests.getFirst();
        assertThat(sent.path()).isEqualTo("/models/model-a:generateContent");
        assertThat(sent.apiKeyHeader()).isEqualTo(API_KEY);
        JsonNode body = Json.parse(sent.body());
        assertThat(body.at("/systemInstruction/parts/0/text").asString()).isEqualTo("sistem talimatı");
        assertThat(body.at("/contents/0/parts/0/text").asString()).isEqualTo("görev metni");
        assertThat(body.at("/generationConfig/responseMimeType").asString()).isEqualTo("application/json");
        assertThat(body.at("/generationConfig/responseSchema/type").asString()).isEqualTo("OBJECT");
        assertThat(sent.body()).doesNotContain(API_KEY);
    }

    @Test
    @DisplayName("Geçici hata (503) aynı modelde artan beklemeyle yeniden denenir")
    void retriesSameModelOnTransientError() {
        responses.add(error(503, "UNAVAILABLE", "yoğunluk"));
        responses.add(error(503, "UNAVAILABLE", "yoğunluk"));
        responses.add(ok("{\"tamam\":true}"));

        LlmReply reply = client("model-a", "model-b").generate(request());

        assertThat(reply.text()).isEqualTo("{\"tamam\":true}");
        assertThat(requests).extracting(Received::path)
                .containsExactly("/models/model-a:generateContent", "/models/model-a:generateContent",
                        "/models/model-a:generateContent");
        assertThat(sleeps).containsExactly(Duration.ofMillis(10), Duration.ofMillis(20));
    }

    @Test
    @DisplayName("Model denemeleri tükenince sıradaki modele geçilir")
    void fallsBackToNextModelWhenRetriesAreExhausted() {
        responses.add(error(503, "UNAVAILABLE", "yoğunluk"));
        responses.add(error(500, "INTERNAL", "iç hata"));
        responses.add(error(503, "UNAVAILABLE", "yoğunluk"));
        responses.add(ok("{\"model\":\"b\"}"));

        LlmReply reply = client("model-a", "model-b").generate(request());

        assertThat(reply.text()).isEqualTo("{\"model\":\"b\"}");
        assertThat(requests).hasSize(4);
        assertThat(requests.getLast().path()).isEqualTo("/models/model-b:generateContent");
    }

    @Test
    @DisplayName("Kaldırılmış model (404) yeniden denenmez; hemen sıradaki modele geçilir")
    void skipsUnavailableModelWithoutRetrying() {
        responses.add(error(404, "NOT_FOUND", "model artık yok"));
        responses.add(ok("{}"));

        client("eski-model", "model-b").generate(request());

        assertThat(requests).extracting(Received::path)
                .containsExactly("/models/eski-model:generateContent", "/models/model-b:generateContent");
        assertThat(sleeps).isEmpty();
    }

    @Test
    @DisplayName("Dakikalık kota aşımında (429) API'nin önerdiği süre kadar beklenir")
    void waitsForSuggestedDelayOnRateLimit() {
        responses.add(new Canned(429, """
                {"error": {"code": 429, "status": "RESOURCE_EXHAUSTED", "message": "kota",
                 "details": [{"@type": "type.googleapis.com/google.rpc.RetryInfo", "retryDelay": "2s"}]}}"""));
        responses.add(ok("{}"));

        client("model-a").generate(request());

        assertThat(sleeps).containsExactly(Duration.ofSeconds(3));
    }

    @Test
    @DisplayName("Önerilen bekleme çok uzunsa (günlük kota) beklenmez, sıradaki modele geçilir")
    void doesNotWaitForDailyQuota() {
        responses.add(new Canned(429, """
                {"error": {"code": 429, "status": "RESOURCE_EXHAUSTED", "message": "günlük kota doldu",
                 "details": [{"retryDelay": "40000s"}]}}"""));
        responses.add(ok("{}"));

        client("model-a", "model-b").generate(request());

        assertThat(sleeps).isEmpty();
        assertThat(requests.getLast().path()).isEqualTo("/models/model-b:generateContent");
    }

    @Test
    @DisplayName("Yarıda kesilen yanıt (MAX_TOKENS) kullanılmaz; sıradaki model denenir")
    void incompleteReplyIsNotUsed() {
        responses.add(new Canned(200, """
                {"candidates": [{"content": {"parts": [{"text": "{\\"yarım\\":"}]}, "finishReason": "MAX_TOKENS"}]}"""));
        responses.add(ok("{\"tam\":true}"));

        LlmReply reply = client("model-a", "model-b").generate(request());

        assertThat(reply.text()).isEqualTo("{\"tam\":true}");
    }

    @Test
    @DisplayName("Hiçbir model yanıt vermezse hata tüm denemeleri listeler ve API anahtarını içermez")
    void failsWithAllAttemptsListedAndWithoutLeakingTheKey() {
        responses.add(error(401, "UNAUTHENTICATED", "API key not valid"));
        responses.add(error(503, "UNAVAILABLE", "yoğunluk"));
        responses.add(error(503, "UNAVAILABLE", "yoğunluk"));
        responses.add(error(503, "UNAVAILABLE", "yoğunluk"));

        assertThatThrownBy(() -> client("model-a", "model-b").generate(request()))
                .isInstanceOf(LlmException.class)
                .hasMessageContaining("senaryo-uretimi")
                .hasMessageContaining("model-a, deneme 1: HTTP 401 UNAUTHENTICATED")
                .hasMessageContaining("model-b, deneme 3: HTTP 503 UNAVAILABLE")
                .satisfies(e -> assertThat(e.getMessage()).doesNotContain(API_KEY));
        assertThat(String.join("\n", log)).doesNotContain(API_KEY);
    }

    @Test
    @DisplayName("Anahtar tanımlı değilse istemci oluşturulamaz")
    void requiresAnApiKey() {
        assertThatThrownBy(() -> new GeminiClient(" ", List.of("model-a"), "http://localhost",
                GeminiClient.Settings.defaults(), sleeps::add, log::add))
                .isInstanceOf(LlmException.class)
                .hasMessageContaining("GEMINI_API_KEY");
    }

    private GeminiClient client(String... models) {
        return new GeminiClient(API_KEY, List.of(models), "http://127.0.0.1:" + server.getAddress().getPort(),
                new GeminiClient.Settings(Duration.ofSeconds(10), 3, Duration.ofMillis(10)), sleeps::add, log::add);
    }

    private static LlmRequest request() {
        return new LlmRequest("senaryo-uretimi", "sistem talimatı", "görev metni",
                "{\"type\": \"OBJECT\", \"properties\": {\"a\": {\"type\": \"INTEGER\"}}}");
    }

    private static Canned ok(String text) {
        String escaped = Json.MAPPER.writeValueAsString(text);
        return new Canned(200, "{\"candidates\": [{\"content\": {\"parts\": [{\"text\": " + escaped
                + "}]}, \"finishReason\": \"STOP\"}]}");
    }

    private static Canned error(int status, String code, String message) {
        return new Canned(status, "{\"error\": {\"code\": " + status + ", \"status\": \"" + code
                + "\", \"message\": \"" + message + "\"}}");
    }
}
