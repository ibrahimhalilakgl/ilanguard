package com.ilanguard.aiagent.scenario;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.ilanguard.aiagent.requirements.RequirementsDocument;
import com.ilanguard.aiagent.support.Json;

import tools.jackson.databind.JsonNode;

/**
 * Dil modelinin ürettiği bir senaryoyu çalıştırılmadan önce denetler.
 *
 * <p>Modelin çıktısına güvenilmez: her senaryo burada gereksinim dokümanından çıkarılan değerlere
 * (gereksinim kimlikleri, bulgu kodları, ilan durumları, hata kodları) ve çalıştırıcının desteklediği
 * biçime karşı sınanır. Denetimden geçmeyen senaryo, nedenleriyle birlikte modele geri gönderilir.
 */
public final class ScenarioValidator {

    /** Test tekniği kodları ve raporda görünen adları. */
    public static final Map<String, String> TECHNIQUES = Map.of(
            "BOUNDARY", "Sınır değer",
            "EQUIVALENCE", "Eşdeğerlik sınıfı",
            "NEGATIVE", "Hatalı girdi",
            "STATE", "Durum geçişi",
            "ROBUSTNESS", "Dayanıklılık",
            "SECURITY", "Güvenlik");

    /** Senaryoların istek gönderebileceği adresler; bunların dışındaki bir adres reddedilir. */
    public static final List<String> ALLOWED_PATHS =
            List.of("/api/listings", "/api/reference-prices", "/listings", "/admin");

    public static final String CREATE_LISTING_PATH = "/api/listings";
    public static final int MAX_STEPS = 8;

    private static final Pattern PLACEHOLDER = Pattern.compile("\\{([^}]*)}");

    private final RequirementsDocument requirements;

    public ScenarioValidator(RequirementsDocument requirements) {
        this.requirements = requirements;
    }

    /** @return senaryodaki sorunlar; boş liste senaryonun geçerli olduğunu gösterir */
    public List<String> problems(JsonNode scenario) {
        List<String> problems = new ArrayList<>();

        String requirementId = Json.string(scenario, "requirementId");
        if (requirementId == null || !requirements.has(requirementId)) {
            problems.add("requirementId dokümanda yok: " + requirementId);
        }
        String title = Json.string(scenario, "title");
        if (title == null || title.isBlank()) {
            problems.add("title boş");
        }
        String technique = Json.string(scenario, "technique");
        if (technique == null || !TECHNIQUES.containsKey(technique)) {
            problems.add("technique geçersiz: " + technique);
        }

        JsonNode steps = scenario.path("steps");
        if (!steps.isArray() || steps.isEmpty()) {
            problems.add("steps boş");
            return problems;
        }
        if (steps.size() > MAX_STEPS) {
            problems.add("en çok " + MAX_STEPS + " adım olabilir, " + steps.size() + " adım var");
        }

        boolean idSaved = false;
        boolean anyExplicitExpectation = false;
        int number = 0;
        for (JsonNode node : steps) {
            number++;
            String at = "adım " + number + ": ";
            ScenarioStep step = toStep(node);

            boolean post = "POST".equals(step.method());
            if (!post && !"GET".equals(step.method())) {
                problems.add(at + "method GET ya da POST olmalı: " + step.method());
            }
            problems.addAll(pathProblems(at, step.path(), idSaved));

            boolean createsListing = post && CREATE_LISTING_PATH.equals(step.path());
            if (createsListing && step.body() == null) {
                problems.add(at + "POST /api/listings için body zorunlu (boş gövdeyi sınamak için \"\" yaz)");
            }
            if (!createsListing && step.body() != null && !step.body().isBlank()) {
                problems.add(at + "body yalnızca POST /api/listings adımında kullanılabilir");
            }
            for (String problem : BodyTemplate.problems(step.body())) {
                problems.add(at + problem);
            }
            if (step.saveId() && !createsListing) {
                problems.add(at + "saveId yalnızca POST /api/listings adımında true olabilir");
            }

            Integer status = step.expectedStatus();
            if (status != null && (status < 100 || status > 599)) {
                problems.add(at + "expectedStatus geçerli bir HTTP durum kodu değil: " + status);
            } else if (status != null && status >= 500) {
                problems.add(at + "5xx yanıtı beklenemez (R1); expectedStatus: " + status);
            }
            if (step.expectedListingStatus() != null
                    && !requirements.listingStatuses().contains(step.expectedListingStatus())) {
                problems.add(at + "expectedListingStatus bilinmiyor: " + step.expectedListingStatus());
            }
            for (String code : step.mustHaveFindings()) {
                if (!requirements.findingCodes().contains(code)) {
                    problems.add(at + "mustHaveFindings içinde bilinmeyen bulgu kodu: " + code);
                }
                if (step.mustNotHaveFindings().contains(code)) {
                    problems.add(at + "aynı bulgu hem bekleniyor hem beklenmiyor: " + code);
                }
            }
            for (String code : step.mustNotHaveFindings()) {
                if (!requirements.findingCodes().contains(code)) {
                    problems.add(at + "mustNotHaveFindings içinde bilinmeyen bulgu kodu: " + code);
                }
            }
            if (step.expectedError() != null) {
                if (!requirements.errorCodes().contains(step.expectedError())) {
                    problems.add(at + "expectedError bilinmiyor: " + step.expectedError());
                }
                if (status != null && (status < 400 || status > 499)) {
                    problems.add(at + "expectedError varken expectedStatus 4xx olmalı: " + status);
                }
            }

            anyExplicitExpectation |= step.hasExplicitExpectation();
            idSaved |= step.saveId();
        }

        if (!anyExplicitExpectation && !"R1".equals(requirementId)) {
            problems.add("hiçbir adımda beklenen sonuç yok; en az bir adım durum kodu, ilan durumu, bulgu, "
                    + "hata kodu ya da gövde beklentisi içermeli");
        }
        return problems;
    }

    private static List<String> pathProblems(String at, String path, boolean idSaved) {
        if (path == null || path.isBlank()) {
            return List.of(at + "path boş");
        }
        List<String> problems = new ArrayList<>();
        boolean allowed = ALLOWED_PATHS.stream().anyMatch(prefix -> path.equals(prefix)
                || path.startsWith(prefix + "/") || path.startsWith(prefix + "?"));
        if (!allowed) {
            problems.add(at + "path izin verilen adreslerden biriyle başlamalı " + ALLOWED_PATHS + ": " + path);
        }
        Matcher placeholder = PLACEHOLDER.matcher(path);
        while (placeholder.find()) {
            if (!placeholder.group(1).equals("id")) {
                problems.add(at + "bilinmeyen yer tutucu: " + placeholder.group());
            } else if (!idSaved) {
                problems.add(at + "{id} kullanılmış ama önceki hiçbir adımda saveId: true yok");
            }
        }
        try {
            URI.create("http://localhost" + path.replace("{id}", "1"));
        } catch (IllegalArgumentException e) {
            problems.add(at + "path geçerli bir adres değil (boşluk ve özel karakterler %XX olarak yazılmalı): " + path);
        }
        return problems;
    }

    /** Denetimden geçmiş senaryoyu, ajanın verdiği kimlikle birlikte kayda çevirir. */
    public Scenario toScenario(String id, JsonNode scenario) {
        List<ScenarioStep> steps = new ArrayList<>();
        for (JsonNode step : scenario.path("steps")) {
            steps.add(toStep(step));
        }
        return new Scenario(id, Json.string(scenario, "requirementId"), Json.string(scenario, "title").strip(),
                Json.string(scenario, "technique"), List.copyOf(steps));
    }

    private static ScenarioStep toStep(JsonNode step) {
        String method = Json.string(step, "method");
        String description = Json.string(step, "description");
        return new ScenarioStep(
                description == null ? "" : description.strip(),
                method == null ? null : method.strip().toUpperCase(),
                Json.string(step, "path"),
                Json.string(step, "body"),
                Json.bool(step, "saveId"),
                Json.integer(step, "expectedStatus"),
                blankToNull(Json.string(step, "expectedListingStatus")),
                nonBlank(Json.strings(step, "mustHaveFindings")),
                nonBlank(Json.strings(step, "mustNotHaveFindings")),
                blankToNull(Json.string(step, "expectedError")),
                nonBlank(Json.strings(step, "bodyContains")),
                nonBlank(Json.strings(step, "bodyNotContains")));
    }

    /** Model "beklenti yok" demek için bazen boş metin içeren liste döndürür; boş öğeler beklenti sayılmaz. */
    private static List<String> nonBlank(List<String> values) {
        return values.stream().filter(value -> !value.isBlank()).toList();
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }
}
