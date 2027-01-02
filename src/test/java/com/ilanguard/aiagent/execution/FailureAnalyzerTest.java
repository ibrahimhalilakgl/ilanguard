package com.ilanguard.aiagent.execution;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import com.ilanguard.aiagent.execution.Diagnosis.Verdict;
import com.ilanguard.aiagent.llm.LlmRequest;
import com.ilanguard.aiagent.llm.ScriptedLlmClient;
import com.ilanguard.aiagent.requirements.RequirementsDocument;
import com.ilanguard.aiagent.scenario.Scenario;
import com.ilanguard.aiagent.scenario.ScenarioStep;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Analizci sahte bir dil modeliyle sınanır: modelin hükmünün kod tarafından nasıl sınırlandığı. */
@DisplayName("Hata analizcisi")
class FailureAnalyzerTest {

    private static final RequirementsDocument REQUIREMENTS = RequirementsDocument.parse("""
            ### K3 – Fiyat anomali tespiti
            | Kimlik | Kural | Bulgu | Düzey |
            |---|---|---|---|
            | K3.2 | Fiyat, referans fiyatın %65'inden düşükse şüpheli derecede düşüktür. | `PRICE_SUSPICIOUSLY_LOW` | UYARI |

            Tam sınır değerleri (referansın %65'i ve %135'i) normal kabul edilir.
            """);

    @Test
    @DisplayName("Başarısızlık yoksa model çağrılmaz")
    void noFailuresNoModelCall() {
        ScriptedLlmClient llm = new ScriptedLlmClient();

        assertThat(new FailureAnalyzer(llm).analyze(REQUIREMENTS, List.of(), 2027)).isEmpty();
        assertThat(llm.requests()).isEmpty();
    }

    @Test
    @DisplayName("İstek, isteği, beklenen ve gerçekleşen yanıtı, karşılanmayan beklentiyi ve logları modele verir")
    void promptCarriesRequestResponseFailedChecksAndLogs() {
        ScriptedLlmClient llm = new ScriptedLlmClient(reply(finding("S-K3.2-01", "APPLICATION_DEFECT", null)));
        ScenarioResult failure = mismatch("S-K3.2-01", List.of(
                log("INFO", "İlan değerlendirildi", null),
                log("ERROR", "Servlet.service() threw exception",
                        "java.lang.ArithmeticException: / by zero\n    at com.ilanguard.rules.PriceAnomalyDetector.evaluate(PriceAnomalyDetector.java:31)")));

        new FailureAnalyzer(llm).analyze(REQUIREMENTS, List.of(failure), 2027);

        LlmRequest request = llm.requests().getFirst();
        assertThat(request.label()).isEqualTo("hata-analizi");
        assertThat(request.prompt())
                .contains("## S-K3.2-01 — Sınırdaki fiyat normal sayılır (gereksinim K3.2)")
                .contains("Adım 1: POST /api/listings  [BAŞARISIZ]")
                .contains("- İstek gövdesi: {\"price\": 689000}")
                .contains("- Beklenen: HTTP 201, bulunmaması gereken bulgular [PRICE_SUSPICIOUSLY_LOW]")
                .contains("- Gerçekleşen: HTTP 201")
                .contains("- Yanıt gövdesi: {\"status\": \"FLAGGED\"}")
                .contains("- Karşılanmayan beklenti: bulgu yok — beklenen: PRICE_SUSPICIOUSLY_LOW bulunmamalı; "
                        + "gerçekleşen: bulgular: PRICE_SUSPICIOUSLY_LOW")
                .contains("ERROR com.ilanguard.Ornek - Servlet.service() threw exception")
                .contains("at com.ilanguard.rules.PriceAnomalyDetector.evaluate(PriceAnomalyDetector.java:31)")
                .doesNotContain("İlan değerlendirildi")
                .contains("İçinde bulunulan yıl: 2027.")
                .contains("| K3.2 | Fiyat, referans fiyatın %65'inden düşükse");
    }

    @Test
    @DisplayName("Modelin 'uygulama hatası' hükmü neden, kanıt ve öneriyle birlikte alınır")
    void applicationDefectVerdictIsAccepted() {
        ScriptedLlmClient llm = new ScriptedLlmClient(reply(finding("S-K3.2-01", "APPLICATION_DEFECT", null)));

        Diagnosis diagnosis = new FailureAnalyzer(llm)
                .analyze(REQUIREMENTS, List.of(mismatch("S-K3.2-01", List.of())), 2027).get("S-K3.2-01");

        assertThat(diagnosis.verdict()).isEqualTo(Verdict.APPLICATION_DEFECT);
        assertThat(diagnosis.cause()).isEqualTo("Sınır karşılaştırması hatalı.");
        assertThat(diagnosis.evidence()).isEqualTo("\"status\": \"FLAGGED\"");
        assertThat(diagnosis.suggestion()).isEqualTo("Karşılaştırmayı düzeltin.");
        assertThat(diagnosis.note()).isNull();
        assertThat(diagnosis.failsTheStage()).isTrue();
    }

    @Test
    @DisplayName("'Senaryo hatası' hükmü, dayandığı cümle gereksinim dokümanında aynen geçiyorsa kabul edilir")
    void scenarioErrorIsAcceptedOnlyWithAQuoteFromTheRequirements() {
        ScriptedLlmClient llm = new ScriptedLlmClient(reply(
                finding("S-K3.2-01", "SCENARIO_ERROR",
                        "Tam sınır değerleri (referansın  %65'i ve %135'i) normal kabul edilir."),
                finding("S-K3.2-02", "SCENARIO_ERROR", "Sınırın bir kuruş altı da normal kabul edilir."),
                finding("S-K3.2-03", "SCENARIO_ERROR", null),
                finding("S-K3.2-04", "SCENARIO_ERROR", "normal")));

        Map<String, Diagnosis> diagnoses = new FailureAnalyzer(llm).analyze(REQUIREMENTS, List.of(
                mismatch("S-K3.2-01", List.of()), mismatch("S-K3.2-02", List.of()),
                mismatch("S-K3.2-03", List.of()), mismatch("S-K3.2-04", List.of())), 2027);

        Diagnosis accepted = diagnoses.get("S-K3.2-01");
        assertThat(accepted.verdict()).isEqualTo(Verdict.SCENARIO_ERROR);
        assertThat(accepted.requirementQuote()).startsWith("Tam sınır değerleri");
        assertThat(accepted.failsTheStage()).isFalse();
        for (String rejected : List.of("S-K3.2-02", "S-K3.2-03", "S-K3.2-04")) {
            assertThat(diagnoses.get(rejected).verdict()).as(rejected).isEqualTo(Verdict.INCONCLUSIVE);
            assertThat(diagnoses.get(rejected).note()).as(rejected).contains("hüküm kabul edilmedi");
            assertThat(diagnoses.get(rejected).failsTheStage()).as(rejected).isTrue();
        }
    }

    @Test
    @DisplayName("Kesin bulgu modelin görüşüne bırakılmaz: 5xx ya da logda hata varsa sonuç uygulama hatasıdır")
    void definiteDefectsCannotBeExcusedByTheModel() {
        ScriptedLlmClient llm = new ScriptedLlmClient(reply(
                finding("S-5XX", "SCENARIO_ERROR", "Tam sınır değerleri (referansın %65'i ve %135'i) normal kabul edilir."),
                finding("S-LOG", "INCONCLUSIVE", null)));
        ScenarioResult serverError = result("S-5XX", 500, "{\"status\": 500}", List.of());
        ScenarioResult errorLog = result("S-LOG", 201, "{\"status\": \"APPROVED\", \"findings\": []}",
                List.of(log("ERROR", "Bildirim gönderilemedi", null)));

        Map<String, Diagnosis> diagnoses = new FailureAnalyzer(llm).analyze(REQUIREMENTS, List.of(serverError, errorLog), 2027);

        assertThat(diagnoses.get("S-5XX").verdict()).isEqualTo(Verdict.APPLICATION_DEFECT);
        assertThat(diagnoses.get("S-5XX").note()).contains("Model \"Senaryo hatası\" dedi")
                .contains("uygulama 5xx yanıtı döndü");
        assertThat(diagnoses.get("S-5XX").requirementQuote()).isNull();
        assertThat(diagnoses.get("S-LOG").verdict()).isEqualTo(Verdict.APPLICATION_DEFECT);
        assertThat(diagnoses.get("S-LOG").note()).contains("uygulama logunda 1 hata kaydı var");
    }

    @Test
    @DisplayName("Modelin değerlendirmediği başarısızlık belirsiz sayılır; kesin bulguysa yine uygulama hatasıdır")
    void failuresTheModelSkipsAreInconclusive() {
        ScriptedLlmClient llm = new ScriptedLlmClient(reply(finding("S-BASKA", "APPLICATION_DEFECT", null)));

        Map<String, Diagnosis> diagnoses = new FailureAnalyzer(llm).analyze(REQUIREMENTS, List.of(
                mismatch("S-K3.2-01", List.of()), result("S-5XX", 500, "{}", List.of())), 2027);

        assertThat(diagnoses).containsOnlyKeys("S-K3.2-01", "S-5XX");
        assertThat(diagnoses.get("S-K3.2-01").verdict()).isEqualTo(Verdict.INCONCLUSIVE);
        assertThat(diagnoses.get("S-K3.2-01").note()).isEqualTo("Model bu başarısızlığı değerlendirmedi.");
        assertThat(diagnoses.get("S-5XX").verdict()).isEqualTo(Verdict.APPLICATION_DEFECT);
        assertThat(diagnoses.get("S-5XX").cause()).isEqualTo("uygulama 5xx yanıtı döndü");
    }

    @Test
    @DisplayName("Modele ulaşılamazsa analiz hata fırlatmaz; başarısızlıklar belirsiz kalır ve aşamayı başarısız kılar")
    void unreachableModelLeavesFailuresInconclusive() {
        ScriptedLlmClient llm = new ScriptedLlmClient();

        Diagnosis diagnosis = new FailureAnalyzer(llm)
                .analyze(REQUIREMENTS, List.of(mismatch("S-K3.2-01", List.of())), 2027).get("S-K3.2-01");

        assertThat(diagnosis.verdict()).isEqualTo(Verdict.INCONCLUSIVE);
        assertThat(diagnosis.note()).isEqualTo("Dil modeline ulaşılamadığı için neden analizi yapılamadı.");
        assertThat(diagnosis.failsTheStage()).isTrue();
    }

    @Test
    @DisplayName("Tek istekte incelenen başarısızlık sayısı sınırlıdır; fazlası belirsiz sayılır")
    void limitsTheNumberOfFailuresPerRequest() {
        List<ScenarioResult> failures = new ArrayList<>();
        for (int i = 1; i <= FailureAnalyzer.MAX_FAILURES_PER_REQUEST + 1; i++) {
            failures.add(mismatch("S-" + i, List.of()));
        }
        ScriptedLlmClient llm = new ScriptedLlmClient(reply(finding("S-1", "APPLICATION_DEFECT", null)));

        Map<String, Diagnosis> diagnoses = new FailureAnalyzer(llm).analyze(REQUIREMENTS, failures, 2027);

        String beyondLimit = "S-" + (FailureAnalyzer.MAX_FAILURES_PER_REQUEST + 1);
        assertThat(diagnoses).hasSize(failures.size());
        assertThat(llm.requests().getFirst().prompt()).contains("## S-12 —").doesNotContain("## " + beyondLimit + " —");
        assertThat(diagnoses.get(beyondLimit).verdict()).isEqualTo(Verdict.INCONCLUSIVE);
        assertThat(diagnoses.get(beyondLimit).note()).contains("sınırı (12) aşıldığı için değerlendirilmedi");
    }

    @Test
    @DisplayName("Log alıntısında uyarı ve hata kayıtları önceliklidir; uzun log kısaltılır")
    void logExcerptPrefersWarningsAndErrors() {
        List<LogEvent> logs = new ArrayList<>();
        logs.add(log("INFO", "bilgi", null));
        logs.add(log("WARN", "uyarı", null));
        assertThat(FailureAnalyzer.logExcerpt(logs)).contains("uyarı").doesNotContain("bilgi");
        assertThat(FailureAnalyzer.logExcerpt(List.of(log("INFO", "yalnızca bilgi", null)))).contains("yalnızca bilgi");
        assertThat(FailureAnalyzer.logExcerpt(List.of())).isEqualTo("(log kaydı yok)\n");

        List<LogEvent> many = new ArrayList<>();
        for (int i = 0; i < 100; i++) {
            many.add(log("ERROR", "hata " + i, null));
        }
        assertThat(FailureAnalyzer.logExcerpt(many)).contains("hata 39").doesNotContain("hata 40")
                .endsWith("... (log kısaltıldı)\n");
    }

    /** Durum kodu tutan ama bulgu beklentisi karşılanmayan senaryo: sınırdaki fiyat şüpheli işaretlenmiş. */
    private static ScenarioResult mismatch(String id, List<LogEvent> logs) {
        return result(id, 201, "{\"status\": \"FLAGGED\"}", logs);
    }

    private static ScenarioResult result(String id, int status, String body, List<LogEvent> logs) {
        ScenarioStep step = new ScenarioStep("İlan gönder", "POST", "/api/listings", "{\"price\": 689000}", false, 201,
                null, List.of(), List.of("PRICE_SUSPICIOUSLY_LOW"), null, List.of(), List.of());
        String responseBody = body.contains("FLAGGED")
                ? body.replace("}", ", \"findings\": [{\"code\": \"PRICE_SUSPICIOUSLY_LOW\"}]}") : body;
        StepResult stepResult = new StepResult(step, "/api/listings", status, body, 12,
                StepChecker.check(step, status, responseBody), null);
        Scenario scenario = new Scenario(id, "K3.2", "Sınırdaki fiyat normal sayılır", "BOUNDARY", List.of(step));
        return new ScenarioResult(scenario, List.of(stepResult), logs, 15);
    }

    private static LogEvent log(String level, String message, String stackTrace) {
        return new LogEvent(Instant.parse("2027-01-01T10:00:00Z"), level, "com.ilanguard.Ornek", message, stackTrace);
    }

    private static String reply(String... findings) {
        return "{\"findings\": [" + String.join(",", findings) + "]}";
    }

    private static String finding(String scenarioId, String verdict, String quote) {
        return ("{\"scenarioId\": \"%s\", \"verdict\": \"%s\", \"cause\": \" Sınır karşılaştırması hatalı. \", "
                + "\"evidence\": \"\\\"status\\\": \\\"FLAGGED\\\"\", \"requirementQuote\": %s, "
                + "\"suggestion\": \"Karşılaştırmayı düzeltin.\"}")
                .formatted(scenarioId, verdict, quote == null ? "null" : "\"" + quote + "\"");
    }
}
