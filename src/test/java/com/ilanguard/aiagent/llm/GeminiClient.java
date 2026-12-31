package com.ilanguard.aiagent.llm;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;

import com.ilanguard.aiagent.support.Json;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Gemini API istemcisi ({@code generateContent}).
 *
 * <p>Pipeline'ın bir aşaması dış bir servise bağlı olduğu için geçici sorunlara dayanıklıdır:
 * <ul>
 *   <li>Geçici hatalarda (429, 5xx, bağlantı hatası) aynı model artan bekleme süreleriyle yeniden denenir.</li>
 *   <li>Model yanıt veremiyorsa (kota doldu, model kaldırıldı, zaman aşımı) listedeki sıradaki modele geçilir.</li>
 *   <li>Hiçbir model yanıt vermezse tüm denemelerin nedenleriyle birlikte {@link LlmException} fırlatılır.</li>
 * </ul>
 * API anahtarı yalnızca istek başlığında gönderilir; hata mesajlarına ve kayıtlara yazılmaz.
 */
public final class GeminiClient implements LlmClient {

    public static final String DEFAULT_BASE_URL = "https://generativelanguage.googleapis.com/v1beta";

    /** Öncelik sırasıyla denenecek modeller; {@code GEMINI_MODELS} ortam değişkeniyle değiştirilebilir. */
    public static final List<String> DEFAULT_MODELS =
            List.of("gemini-3.8-flash", "gemini-3.5-flash", "gemini-3.1-flash-lite");

    /** API'nin önerdiği bekleme bundan uzunsa (ör. günlük kota) beklenmez, sıradaki modele geçilir. */
    private static final Duration LONGEST_ACCEPTABLE_WAIT = Duration.ofSeconds(60);

    /**
     * @param requestTimeout   tek bir isteğin en uzun süresi
     * @param attemptsPerModel geçici hatalarda bir modelin en çok kaç kez deneneceği
     * @param firstBackoff     ilk yeniden denemeden önceki bekleme; her denemede iki katına çıkar
     */
    public record Settings(Duration requestTimeout, int attemptsPerModel, Duration firstBackoff) {

        public static Settings defaults() {
            return new Settings(Duration.ofSeconds(360), 3, Duration.ofSeconds(10));
        }
    }

    private record Outcome(LlmReply reply, String failure, boolean retryable, Duration retryAfter) {

        static Outcome ok(LlmReply reply) {
            return new Outcome(reply, null, false, null);
        }

        static Outcome tryNextModel(String failure) {
            return new Outcome(null, failure, false, null);
        }

        static Outcome retry(String failure, Duration retryAfter) {
            return new Outcome(null, failure, true, retryAfter);
        }
    }

    private final String apiKey;
    private final List<String> models;
    private final String baseUrl;
    private final Settings settings;
    private final Consumer<Duration> sleeper;
    private final Consumer<String> log;
    private final HttpClient http;

    public GeminiClient(String apiKey, List<String> models, String baseUrl, Settings settings,
                        Consumer<Duration> sleeper, Consumer<String> log) {
        if (apiKey == null || apiKey.isBlank()) {
            throw new LlmException("Gemini API anahtarı tanımlı değil (GEMINI_API_KEY).");
        }
        if (models.isEmpty()) {
            throw new LlmException("Denenecek model listesi boş.");
        }
        this.apiKey = apiKey.strip();
        this.models = List.copyOf(models);
        this.baseUrl = baseUrl;
        this.settings = settings;
        this.sleeper = sleeper;
        this.log = log;
        this.http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(20)).build();
    }

    /** Anahtarı {@code GEMINI_API_KEY}, model listesini (isteğe bağlı) {@code GEMINI_MODELS} ortam değişkeninden okur. */
    public static GeminiClient fromEnvironment(Consumer<String> log) {
        String configuredModels = System.getenv("GEMINI_MODELS");
        List<String> models = configuredModels == null || configuredModels.isBlank()
                ? DEFAULT_MODELS
                : Arrays.stream(configuredModels.split(",")).map(String::strip).filter(m -> !m.isEmpty()).toList();
        return new GeminiClient(System.getenv("GEMINI_API_KEY"), models, DEFAULT_BASE_URL, Settings.defaults(),
                GeminiClient::sleep, log);
    }

    @Override
    public LlmReply generate(LlmRequest request) {
        String body = requestBody(request);
        List<String> failures = new ArrayList<>();
        for (String model : models) {
            for (int attempt = 1; attempt <= settings.attemptsPerModel(); attempt++) {
                Outcome outcome = send(model, body);
                if (outcome.reply() != null) {
                    LlmReply reply = outcome.reply();
                    log.accept("[%s] %s yanıt verdi: %d ms, girdi %d / çıktı %d / akıl yürütme %d token".formatted(
                            request.label(), reply.model(), reply.durationMs(), reply.promptTokens(),
                            reply.outputTokens(), reply.thinkingTokens()));
                    return reply;
                }
                failures.add("%s, deneme %d: %s".formatted(model, attempt, outcome.failure()));
                log.accept("[%s] %s, deneme %d başarısız: %s".formatted(
                        request.label(), model, attempt, outcome.failure()));
                if (!outcome.retryable() || attempt == settings.attemptsPerModel()) {
                    break;
                }
                sleeper.accept(outcome.retryAfter() != null
                        ? outcome.retryAfter()
                        : settings.firstBackoff().multipliedBy(1L << (attempt - 1)));
            }
        }
        throw new LlmException("Dil modelinden yanıt alınamadı (" + request.label() + "):\n - "
                + String.join("\n - ", failures));
    }

    private static String requestBody(LlmRequest request) {
        ObjectNode root = Json.MAPPER.createObjectNode();
        if (request.systemInstruction() != null && !request.systemInstruction().isBlank()) {
            root.putObject("systemInstruction").putArray("parts").addObject().put("text", request.systemInstruction());
        }
        ObjectNode content = root.putArray("contents").addObject();
        content.put("role", "user");
        content.putArray("parts").addObject().put("text", request.prompt());
        ObjectNode generationConfig = root.putObject("generationConfig");
        generationConfig.put("responseMimeType", "application/json");
        if (request.responseSchemaJson() != null) {
            generationConfig.set("responseSchema", Json.parse(request.responseSchemaJson()));
        }
        return root.toString();
    }

    private Outcome send(String model, String body) {
        HttpRequest request = HttpRequest.newBuilder(URI.create(baseUrl + "/models/" + model + ":generateContent"))
                .timeout(settings.requestTimeout())
                .header("Content-Type", "application/json")
                .header("x-goog-api-key", apiKey)
                .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                .build();
        long started = System.nanoTime();
        HttpResponse<String> response;
        try {
            response = http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (HttpTimeoutException e) {
            // Aynı modeli yeniden beklemek aşamayı çok uzatır; sıradaki model denenir.
            return Outcome.tryNextModel("zaman aşımı (" + settings.requestTimeout().toSeconds() + " sn)");
        } catch (IOException e) {
            return Outcome.retry("bağlantı hatası: " + e.getClass().getSimpleName(), null);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new LlmException("Dil modeli isteği yarıda kesildi.");
        }
        long durationMs = (System.nanoTime() - started) / 1_000_000;

        int status = response.statusCode();
        if (status == 200) {
            return parseReply(model, response.body(), durationMs);
        }
        JsonNode error = errorOf(response.body());
        String failure = "HTTP " + status + " " + error.path("status").asString("") + " – "
                + shorten(error.path("message").asString("yanıt gövdesi okunamadı"));
        if (status != 429 && status < 500) {
            return Outcome.tryNextModel(failure);
        }
        Duration suggested = suggestedRetryDelay(error);
        if (suggested != null && suggested.compareTo(LONGEST_ACCEPTABLE_WAIT) > 0) {
            return Outcome.tryNextModel(failure + " (önerilen bekleme " + suggested.toSeconds() + " sn)");
        }
        return Outcome.retry(failure, suggested);
    }

    private static Outcome parseReply(String requestedModel, String body, long durationMs) {
        JsonNode root;
        try {
            root = Json.parse(body);
        } catch (RuntimeException e) {
            return Outcome.tryNextModel("yanıt gövdesi JSON değil");
        }
        JsonNode candidate = root.path("candidates").path(0);
        String finishReason = candidate.path("finishReason").asString("");
        StringBuilder text = new StringBuilder();
        for (JsonNode part : candidate.path("content").path("parts")) {
            if (part.path("thought").asBoolean(false)) {
                continue;
            }
            JsonNode partText = part.path("text");
            if (partText.isString()) {
                text.append(partText.stringValue());
            }
        }
        if (!"STOP".equals(finishReason) || text.isEmpty()) {
            String blockReason = root.path("promptFeedback").path("blockReason").asString("");
            return Outcome.tryNextModel("model yanıtı tamamlamadı (finishReason="
                    + (finishReason.isEmpty() ? "yok" : finishReason)
                    + (blockReason.isEmpty() ? "" : ", blockReason=" + blockReason) + ")");
        }
        JsonNode usage = root.path("usageMetadata");
        return Outcome.ok(new LlmReply(
                text.toString(),
                root.path("modelVersion").asString(requestedModel),
                usage.path("promptTokenCount").asInt(0),
                usage.path("candidatesTokenCount").asInt(0),
                usage.path("thoughtsTokenCount").asInt(0),
                durationMs));
    }

    private static JsonNode errorOf(String body) {
        try {
            return Json.parse(body).path("error");
        } catch (RuntimeException e) {
            return Json.MAPPER.createObjectNode();
        }
    }

    /** 429 yanıtlarındaki {@code RetryInfo.retryDelay} alanı ("34s", "1.5s"). */
    private static Duration suggestedRetryDelay(JsonNode error) {
        for (JsonNode detail : error.path("details")) {
            String delay = detail.path("retryDelay").asString("");
            if (delay.endsWith("s")) {
                try {
                    double seconds = Double.parseDouble(delay.substring(0, delay.length() - 1));
                    return Duration.ofMillis((long) (seconds * 1000) + 1000);
                } catch (NumberFormatException e) {
                    return null;
                }
            }
        }
        return null;
    }

    private static String shorten(String message) {
        String singleLine = message.replaceAll("\\s+", " ").strip();
        return singleLine.length() <= 240 ? singleLine : singleLine.substring(0, 240) + "…";
    }

    private static void sleep(Duration duration) {
        try {
            Thread.sleep(duration);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new LlmException("Dil modeli beklemesi yarıda kesildi.");
        }
    }
}
