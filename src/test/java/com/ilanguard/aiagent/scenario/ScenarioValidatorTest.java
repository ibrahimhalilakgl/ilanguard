package com.ilanguard.aiagent.scenario;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.List;

import com.ilanguard.aiagent.requirements.RequirementsDocument;
import com.ilanguard.aiagent.support.Json;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/** Denetleyici, dil modelinin üretebileceği hatalı senaryoları yakalamalıdır. */
@DisplayName("Senaryo denetleyicisi")
class ScenarioValidatorTest {

    private static final String CLEAN_LISTING = "{\\\"title\\\": \\\"Clio\\\", \\\"price\\\": 1060000}";

    private final ScenarioValidator validator =
            new ScenarioValidator(RequirementsDocument.read(Path.of("docs", "gereksinimler.md")));

    @Test
    @DisplayName("Dokümana ve biçime uyan çok adımlı senaryo geçerlidir ve kayda çevrilir")
    void acceptsWellFormedScenario() {
        JsonNode scenario = Json.parse("""
                {"requirementId": "A2", "title": " Onaylanan ilan yeniden karara bağlanamaz ", "technique": "STATE",
                 "steps": [
                   {"description": "Şüpheli ilan gönder", "method": "post", "path": "/api/listings",
                    "body": "%s", "saveId": true, "expectedStatus": 201, "expectedListingStatus": "FLAGGED",
                    "mustHaveFindings": ["PRICE_SUSPICIOUSLY_LOW"], "mustNotHaveFindings": ["LICENSE_NOT_FOUND"]},
                   {"description": "Onayla", "method": "POST", "path": "/api/listings/{id}/approve",
                    "body": null, "saveId": false, "expectedStatus": 200, "expectedListingStatus": "APPROVED"},
                   {"description": "Yeniden reddetmeyi dene", "method": "POST", "path": "/api/listings/{id}/reject",
                    "saveId": false, "expectedStatus": 409, "expectedError": "LISTING_NOT_REVIEWABLE"},
                   {"description": "Sayfada görünür", "method": "GET", "path": "/listings/{id}",
                    "saveId": false, "expectedStatus": 200, "bodyContains": ["Clio"]}
                 ]}
                """.formatted(CLEAN_LISTING));

        assertThat(validator.problems(scenario)).isEmpty();

        Scenario converted = validator.toScenario("S-A2-01", scenario);
        assertThat(converted.id()).isEqualTo("S-A2-01");
        assertThat(converted.title()).isEqualTo("Onaylanan ilan yeniden karara bağlanamaz");
        assertThat(converted.steps()).hasSize(4);
        ScenarioStep first = converted.steps().getFirst();
        assertThat(first.method()).isEqualTo("POST");
        assertThat(first.body()).isEqualTo("{\"title\": \"Clio\", \"price\": 1060000}");
        assertThat(first.saveId()).isTrue();
        assertThat(first.mustHaveFindings()).containsExactly("PRICE_SUSPICIOUSLY_LOW");
        assertThat(converted.steps().get(1).body()).isNull();
        assertThat(converted.steps().get(2).expectedError()).isEqualTo("LISTING_NOT_REVIEWABLE");
        assertThat(converted.steps().get(3).bodyContains()).containsExactly("Clio");
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource(delimiter = '|', textBlock = """
            requirementId   | "K9.9"                      | requirementId dokümanda yok: K9.9
            title           | "  "                        | title boş
            technique       | "RASTGELE"                  | technique geçersiz: RASTGELE
            steps           | []                          | steps boş
            """)
    @DisplayName("Senaryonun başlık alanları denetlenir")
    void rejectsInvalidScenarioFields(String field, String json, String expectedProblem) {
        ObjectNode scenario = validScenario();
        scenario.set(field, Json.parse(json));

        assertThat(validator.problems(scenario)).contains(expectedProblem);
    }

    @ParameterizedTest(name = "{0} = {1}")
    @CsvSource(delimiter = '|', textBlock = """
            method                | "DELETE"                   | adım 1: method GET ya da POST olmalı: DELETE
            path                  | "/actuator/env"            | path izin verilen adreslerden biriyle başlamalı
            path                  | "/api/listingsX"           | path izin verilen adreslerden biriyle başlamalı
            path                  | "http://ornek.com/api"     | path izin verilen adreslerden biriyle başlamalı
            path                  | "/api/listings/{ilan}"     | adım 1: bilinmeyen yer tutucu: {ilan}
            path                  | "/api/listings/{id}"       | adım 1: {id} kullanılmış ama önceki hiçbir adımda saveId: true yok
            path                  | "/api/listings?status=A B" | path geçerli bir adres değil
            expectedStatus        | 500                        | adım 1: 5xx yanıtı beklenemez (R1); expectedStatus: 500
            expectedStatus        | 42                         | adım 1: expectedStatus geçerli bir HTTP durum kodu değil: 42
            expectedListingStatus | "PENDING"                  | adım 1: expectedListingStatus bilinmiyor: PENDING
            mustHaveFindings      | ["PRICE_TOO_LOW"]          | adım 1: mustHaveFindings içinde bilinmeyen bulgu kodu: PRICE_TOO_LOW
            mustNotHaveFindings   | ["UYDURMA_KOD"]            | adım 1: mustNotHaveFindings içinde bilinmeyen bulgu kodu: UYDURMA_KOD
            expectedError         | "NOT_FOUND"                | adım 1: expectedError bilinmiyor: NOT_FOUND
            """)
    @DisplayName("Adımdaki geçersiz değerler, hangi adımda olduğuyla birlikte raporlanır")
    void rejectsInvalidStepValues(String field, String json, String expectedProblem) {
        ObjectNode scenario = validScenario();
        ((ObjectNode) scenario.path("steps").path(0)).set(field, Json.parse(json));

        assertThat(validator.problems(scenario)).anySatisfy(problem -> assertThat(problem).contains(expectedProblem));
    }

    @Test
    @DisplayName("Gövde yalnızca ilan gönderme adımında bulunur; ilan gönderme adımında zorunludur")
    void bodyBelongsOnlyToListingSubmission() {
        ObjectNode withoutBody = validScenario();
        ((ObjectNode) withoutBody.path("steps").path(0)).putNull("body");
        ObjectNode getWithBody = validScenario();
        ((ObjectNode) getWithBody.path("steps").path(0)).put("method", "GET");
        ObjectNode emptyBody = validScenario();
        ((ObjectNode) emptyBody.path("steps").path(0)).put("body", "");

        assertThat(validator.problems(withoutBody))
                .containsExactly("adım 1: POST /api/listings için body zorunlu (boş gövdeyi sınamak için \"\" yaz)");
        assertThat(validator.problems(getWithBody)).containsExactly(
                "adım 1: body yalnızca POST /api/listings adımında kullanılabilir",
                "adım 1: saveId yalnızca POST /api/listings adımında true olabilir");
        assertThat(validator.problems(emptyBody)).isEmpty();
    }

    @Test
    @DisplayName("Çelişen beklentiler reddedilir: aynı bulgu hem beklenip hem yasaklanamaz, hata kodu 2xx ile beklenemez")
    void rejectsContradictoryExpectations() {
        ObjectNode scenario = validScenario();
        ObjectNode step = (ObjectNode) scenario.path("steps").path(0);
        step.set("mustHaveFindings", Json.parse("[\"MILEAGE_NEGATIVE\"]"));
        step.set("mustNotHaveFindings", Json.parse("[\"MILEAGE_NEGATIVE\"]"));
        step.put("expectedError", "VALIDATION_FAILED");

        assertThat(validator.problems(scenario)).containsExactly(
                "adım 1: aynı bulgu hem bekleniyor hem beklenmiyor: MILEAGE_NEGATIVE",
                "adım 1: expectedError varken expectedStatus 4xx olmalı: 201");
    }

    @Test
    @DisplayName("Hiçbir beklentisi olmayan senaryo reddedilir; yalnızca R1 senaryoları '5xx değil' ile yetinebilir")
    void scenarioMustCheckSomething() {
        ObjectNode vacuous = validScenario();
        ObjectNode step = (ObjectNode) vacuous.path("steps").path(0);
        step.putNull("expectedStatus");
        step.putNull("expectedListingStatus");
        ObjectNode robustness = vacuous.deepCopy();
        robustness.put("requirementId", "R1");

        assertThat(validator.problems(vacuous)).singleElement().asString().startsWith("hiçbir adımda beklenen sonuç yok");
        assertThat(validator.problems(robustness)).isEmpty();
    }

    @Test
    @DisplayName("Listelerdeki boş metinler beklenti sayılmaz; senaryo bu yüzden reddedilmez")
    void blankListEntriesAreIgnored() {
        ObjectNode scenario = validScenario();
        ObjectNode step = (ObjectNode) scenario.path("steps").path(0);
        step.set("mustHaveFindings", Json.parse("[\"\"]"));
        step.set("mustNotHaveFindings", Json.parse("[\" \", \"MILEAGE_NEGATIVE\"]"));
        step.set("bodyNotContains", Json.parse("[\"\"]"));

        assertThat(validator.problems(scenario)).isEmpty();

        ScenarioStep converted = validator.toScenario("S-D3-01", scenario).steps().getFirst();
        assertThat(converted.mustHaveFindings()).isEmpty();
        assertThat(converted.mustNotHaveFindings()).containsExactly("MILEAGE_NEGATIVE");
        assertThat(converted.bodyNotContains()).isEmpty();
    }

    @Test
    @DisplayName("Gövdedeki yineleme kalıbı kabul edilir; hatalı kalıp senaryoyu reddettirir")
    void repeatPlaceholdersInTheBodyAreValidated() {
        ObjectNode valid = validScenario();
        ((ObjectNode) valid.path("steps").path(0)).put("body", "{\"title\": \"{repeat:A:120}\"}");
        ObjectNode invalid = validScenario();
        ((ObjectNode) invalid.path("steps").path(0)).put("body", "{\"title\": \"{repeat:AB:120}\"}");

        assertThat(validator.problems(valid)).isEmpty();
        assertThat(validator.problems(invalid)).singleElement().asString()
                .startsWith("adım 1: geçersiz yineleme kalıbı {repeat:AB:120}");
    }

    @Test
    @DisplayName("Adım sayısı sınırlıdır")
    void limitsTheNumberOfSteps() {
        ObjectNode scenario = validScenario();
        JsonNode step = scenario.path("steps").path(0);
        for (int i = 0; i < ScenarioValidator.MAX_STEPS; i++) {
            ((tools.jackson.databind.node.ArrayNode) scenario.path("steps")).add(step.deepCopy());
        }

        assertThat(validator.problems(scenario)).containsExactly("en çok 8 adım olabilir, 9 adım var");
    }

    @Test
    @DisplayName("Model yanlış türde alan döndürürse denetim hata fırlatmaz, sorunu raporlar")
    void wrongTypesAreReportedNotThrown() {
        JsonNode scenario = Json.parse("""
                {"requirementId": 7, "title": null, "technique": ["BOUNDARY"],
                 "steps": [{"method": 1, "path": null, "expectedStatus": "201", "mustHaveFindings": "X"}]}
                """);

        List<String> problems = validator.problems(scenario);

        assertThat(problems).contains("requirementId dokümanda yok: null", "title boş", "technique geçersiz: null",
                "adım 1: method GET ya da POST olmalı: null", "adım 1: path boş");
    }

    private static ObjectNode validScenario() {
        return (ObjectNode) Json.parse("""
                {"requirementId": "D3", "title": "Kurallardan geçen ilan onaylanır", "technique": "EQUIVALENCE",
                 "steps": [{"description": "Geçerli ilan gönder", "method": "POST", "path": "/api/listings",
                            "body": "%s", "saveId": true, "expectedStatus": 201,
                            "expectedListingStatus": "APPROVED", "mustHaveFindings": [], "mustNotHaveFindings": [],
                            "expectedError": null, "bodyContains": [], "bodyNotContains": []}]}
                """.formatted(CLEAN_LISTING));
    }
}
