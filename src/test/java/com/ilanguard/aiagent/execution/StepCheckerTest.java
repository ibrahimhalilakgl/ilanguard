package com.ilanguard.aiagent.execution;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import com.ilanguard.aiagent.execution.StepChecker.Check;
import com.ilanguard.aiagent.scenario.ScenarioStep;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("Adım denetleyicisi")
class StepCheckerTest {

    private static final String FLAGGED_LISTING = """
            {"id": 7, "title": "Clio", "status": "FLAGGED", "reviewedAt": null,
             "findings": [{"code": "PRICE_SUSPICIOUSLY_LOW", "severity": "WARNING", "message": "düşük"},
                          {"code": "MILEAGE_TOO_HIGH_FOR_AGE", "severity": "WARNING", "message": "yüksek"}]}""";

    @Test
    @DisplayName("Beklentilerin hepsi karşılanıyorsa bütün denetimler geçer")
    void allExpectationsMet() {
        ScenarioStep step = step(201, "FLAGGED", List.of("PRICE_SUSPICIOUSLY_LOW"), List.of("LICENSE_NOT_FOUND"), null,
                List.of("\"title\": \"Clio\""), List.of("<script>"));

        List<Check> checks = StepChecker.check(step, 201, FLAGGED_LISTING);

        assertThat(checks).allMatch(Check::passed);
        assertThat(checks).extracting(Check::name).containsExactly("sunucu hatası yok", "durum kodu", "ilan durumu",
                "bulgu var", "bulgu yok", "gövdede var", "gövdede yok");
    }

    @Test
    @DisplayName("Karşılanmayan her beklenti, beklenen ve gerçekleşen değerle birlikte raporlanır")
    void unmetExpectationsAreReportedWithExpectedAndActual() {
        ScenarioStep step = step(200, "APPROVED", List.of("LICENSE_NOT_ACTIVE"), List.of("PRICE_SUSPICIOUSLY_LOW"), null,
                List.of("Passat"), List.of("Clio"));

        List<Check> failed = StepChecker.check(step, 201, FLAGGED_LISTING).stream()
                .filter(check -> !check.passed()).toList();

        assertThat(failed).containsExactly(
                new Check("durum kodu", false, "HTTP 200", "HTTP 201"),
                new Check("ilan durumu", false, "APPROVED", "FLAGGED"),
                new Check("bulgu var", false, "LICENSE_NOT_ACTIVE bulunmalı",
                        "bulgular: PRICE_SUSPICIOUSLY_LOW, MILEAGE_TOO_HIGH_FOR_AGE"),
                new Check("bulgu yok", false, "PRICE_SUSPICIOUSLY_LOW bulunmamalı",
                        "bulgular: PRICE_SUSPICIOUSLY_LOW, MILEAGE_TOO_HIGH_FOR_AGE"),
                new Check("gövdede var", false, "\"Passat\" geçmeli", "geçmiyor"),
                new Check("gövdede yok", false, "\"Clio\" geçmemeli", "geçiyor"));
    }

    @Test
    @DisplayName("5xx yanıtı, senaryo durum kodu beklemese de her zaman başarısızlıktır (R1)")
    void serverErrorAlwaysFails() {
        ScenarioStep noExpectation = step(null, null, List.of(), List.of(), null, List.of(), List.of());

        assertThat(StepChecker.check(noExpectation, 500, "{\"status\": 500}"))
                .containsExactly(new Check("sunucu hatası yok", false, "5xx dışında bir durum kodu", "HTTP 500"));
        assertThat(StepChecker.check(noExpectation, 404, "bulunamadı"))
                .containsExactly(new Check("sunucu hatası yok", true, "5xx dışında bir durum kodu", "HTTP 404"));
    }

    @Test
    @DisplayName("Hata yanıtındaki hata kodu denetlenir")
    void errorCodeIsChecked() {
        ScenarioStep step = step(400, null, List.of(), List.of(), "VALIDATION_FAILED", List.of(), List.of());

        assertThat(StepChecker.check(step, 400, "{\"error\": \"VALIDATION_FAILED\", \"fields\": {}}"))
                .allMatch(Check::passed);
        assertThat(StepChecker.check(step, 400, "{\"error\": \"MALFORMED_REQUEST\"}"))
                .contains(new Check("hata kodu", false, "VALIDATION_FAILED", "MALFORMED_REQUEST"));
    }

    @Test
    @DisplayName("İlan beklenirken JSON olmayan ya da nesne olmayan yanıt gelirse denetim hata fırlatmaz, başarısız olur")
    void nonJsonBodyFailsInsteadOfThrowing() {
        ScenarioStep step = step(null, "APPROVED", List.of(), List.of(), null, List.of(), List.of());

        assertThat(StepChecker.check(step, 200, "<html>hata sayfası</html>"))
                .contains(new Check("yanıt biçimi", false, "JSON nesnesi", "<html>hata sayfası</html>"));
        assertThat(StepChecker.check(step, 200, "[1, 2]"))
                .contains(new Check("yanıt biçimi", false, "JSON nesnesi", "[1, 2]"));
    }

    @Test
    @DisplayName("Bulgusu olmayan ilanda 'bulunmamalı' beklentisi geçer, 'bulunmalı' beklentisi geçmez")
    void listingWithoutFindings() {
        ScenarioStep step = step(null, null, List.of("MILEAGE_NEGATIVE"), List.of("PRICE_NOT_POSITIVE"), null,
                List.of(), List.of());

        List<Check> checks = StepChecker.check(step, 201, "{\"status\": \"APPROVED\", \"findings\": []}");

        assertThat(checks).contains(
                new Check("bulgu var", false, "MILEAGE_NEGATIVE bulunmalı", "bulgular: yok"),
                new Check("bulgu yok", true, "PRICE_NOT_POSITIVE bulunmamalı", "bulgular: yok"));
    }

    static ScenarioStep step(Integer status, String listingStatus, List<String> mustHave, List<String> mustNotHave,
                             String error, List<String> bodyContains, List<String> bodyNotContains) {
        return new ScenarioStep("adım", "POST", "/api/listings", "{}", false, status, listingStatus, mustHave,
                mustNotHave, error, bodyContains, bodyNotContains);
    }
}
