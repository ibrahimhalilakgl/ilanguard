package com.ilanguard.aiagent.execution;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.ilanguard.aiagent.execution.Diagnosis.Verdict;
import com.ilanguard.aiagent.llm.LlmClient;
import com.ilanguard.aiagent.llm.LlmException;
import com.ilanguard.aiagent.llm.LlmRequest;
import com.ilanguard.aiagent.requirements.RequirementsDocument;
import com.ilanguard.aiagent.scenario.ScenarioStep;
import com.ilanguard.aiagent.support.Json;

import tools.jackson.databind.JsonNode;

/**
 * Başarısız senaryoları dil modeline inceletir: model, gönderilen isteği, beklenen ve gerçekleşen yanıtı ve
 * senaryo sırasında yazılan uygulama loglarını okuyarak olası nedeni ve başarısızlığın kaynağını bildirir.
 *
 * <p>Senaryoların beklentilerini de model ürettiği için başarısızlığın iki olası kaynağı vardır: uygulama
 * hatalıdır ya da senaryonun beklentisi yanlıştır. Modelin hükmü şu kurallarla sınırlanır:
 * <ul>
 *   <li><b>Kesin bulgular modelin görüşüne bırakılmaz.</b> Uygulama {@code 5xx} döndüyse ya da logunda hata
 *       varsa sonuç her zaman "uygulama hatası"dır; model yalnızca nedeni açıklar.</li>
 *   <li><b>"Senaryo hatası" hükmü kanıt ister.</b> Model, uygulamanın davranışını haklı çıkaran cümleyi
 *       gereksinim dokümanından aynen göstermelidir; cümle dokümanda bulunamazsa hüküm kabul edilmez.</li>
 *   <li>Modelin değerlendirmediği ya da değerlendiremediği başarısızlık "belirsiz" sayılır ve aşamayı
 *       başarısız kılar.</li>
 * </ul>
 */
public final class FailureAnalyzer {

    /** Tek istekte incelenecek en çok başarısızlık; fazlası değerlendirilmeden "belirsiz" sayılır. */
    static final int MAX_FAILURES_PER_REQUEST = 12;
    private static final int LONGEST_BODY = 1500;
    private static final int MAX_LOG_LINES = 40;
    private static final int SHORTEST_ACCEPTED_QUOTE = 15;

    private static final String SYSTEM_INSTRUCTION = """
            Sen deneyimli bir yazılım test mühendisisin. Otomatik çalıştırılan test senaryolarından başarısız \
            olanları incelersin. Her başarısızlık için gönderilen isteği, beklenen ve gerçekleşen yanıtı ve \
            uygulamanın o sırada yazdığı logları okur; olası nedeni ve başarısızlığın kaynağını belirlersin.

            Uyman gereken ilkeler:
            - Hükmünü yalnızca gereksinim dokümanına dayandır. Senaryonun beklentisi de, uygulamanın davranışı da \
            yanlış olabilir; hangisinin dokümana uyduğuna bak.
            - Loglarda istisna varsa hangi sınıfta, hangi satırda oluştuğunu ve hangi girdinin tetiklediğini söyle.
            - Kanıtı yanıttan ya da logdan aynen alıntıla; tahmin yürütüyorsan bunu belirt.
            - Yanıtın yalnızca istenen JSON olsun.
            """;

    private static final String RESPONSE_SCHEMA = """
            {
              "type": "OBJECT",
              "properties": {
                "findings": {
                  "type": "ARRAY",
                  "items": {
                    "type": "OBJECT",
                    "properties": {
                      "scenarioId": {"type": "STRING"},
                      "verdict": {"type": "STRING", "enum": ["APPLICATION_DEFECT", "SCENARIO_ERROR", "INCONCLUSIVE"]},
                      "cause": {"type": "STRING"},
                      "evidence": {"type": "STRING"},
                      "requirementQuote": {"type": "STRING", "nullable": true},
                      "suggestion": {"type": "STRING"}
                    },
                    "required": ["scenarioId", "verdict", "cause", "evidence", "suggestion"]
                  }
                }
              },
              "required": ["findings"]
            }
            """;

    private final LlmClient llm;

    public FailureAnalyzer(LlmClient llm) {
        this.llm = llm;
    }

    /**
     * @param failures    başarısız senaryoların sonuçları
     * @param currentYear uygulamanın saatine göre içinde bulunulan yıl; yıla bağlı kuralların (model yılı sınırı,
     *                    araç yaşı) değerlendirilebilmesi için modele verilir
     * @return senaryo kimliği → değerlendirme; her başarısız senaryo için bir kayıt bulunur
     */
    public Map<String, Diagnosis> analyze(RequirementsDocument requirements, List<ScenarioResult> failures,
                                          int currentYear) {
        Map<String, Diagnosis> diagnoses = new LinkedHashMap<>();
        if (failures.isEmpty()) {
            return diagnoses;
        }
        List<ScenarioResult> examined = failures.stream().limit(MAX_FAILURES_PER_REQUEST).toList();

        JsonNode findings;
        String unavailable = null;
        try {
            String reply = llm.generate(new LlmRequest("hata-analizi", SYSTEM_INSTRUCTION,
                    taskPrompt(requirements, examined, currentYear), RESPONSE_SCHEMA)).text();
            findings = parseOrEmpty(reply).path("findings");
        } catch (LlmException e) {
            findings = Json.MAPPER.createArrayNode();
            unavailable = "Dil modeline ulaşılamadığı için neden analizi yapılamadı.";
        }

        for (ScenarioResult failure : failures) {
            String scenarioId = failure.scenario().id();
            JsonNode finding = null;
            for (JsonNode candidate : findings) {
                if (scenarioId.equals(Json.string(candidate, "scenarioId"))) {
                    finding = candidate;
                    break;
                }
            }
            String missing = unavailable != null ? unavailable
                    : examined.contains(failure) ? "Model bu başarısızlığı değerlendirmedi."
                    : "Tek koşuda incelenen başarısızlık sınırı (" + MAX_FAILURES_PER_REQUEST
                            + ") aşıldığı için değerlendirilmedi.";
            diagnoses.put(scenarioId, checked(requirements, failure, finding, missing));
        }
        return diagnoses;
    }

    private static Diagnosis checked(RequirementsDocument requirements, ScenarioResult failure, JsonNode finding,
                                     String missingReason) {
        if (finding == null) {
            return failure.definiteDefect()
                    ? new Diagnosis(Verdict.APPLICATION_DEFECT, definiteReason(failure), "", null, "", missingReason)
                    : new Diagnosis(Verdict.INCONCLUSIVE, "", "", null, "", missingReason);
        }
        String cause = text(finding, "cause");
        String evidence = text(finding, "evidence");
        String suggestion = text(finding, "suggestion");
        String quote = text(finding, "requirementQuote");
        Verdict claimed = verdictOf(Json.string(finding, "verdict"));

        if (failure.definiteDefect()) {
            String note = claimed == Verdict.APPLICATION_DEFECT ? null
                    : "Model \"" + claimed.label() + "\" dedi, ancak " + definiteReason(failure)
                            + "; bu kesin bir bulgu olduğu için sonuç uygulama hatası sayıldı.";
            return new Diagnosis(Verdict.APPLICATION_DEFECT, cause, evidence, null, suggestion, note);
        }
        if (claimed == Verdict.SCENARIO_ERROR && !quotedFrom(requirements, quote)) {
            return new Diagnosis(Verdict.INCONCLUSIVE, cause, evidence, null, suggestion,
                    "Model \"senaryo hatası\" dedi ama dayandığı cümleyi gereksinim dokümanından aynen "
                            + "gösteremedi; hüküm kabul edilmedi.");
        }
        return new Diagnosis(claimed, cause, evidence, claimed == Verdict.SCENARIO_ERROR ? quote : null, suggestion,
                null);
    }

    private static String definiteReason(ScenarioResult failure) {
        if (failure.serverError()) {
            return "uygulama 5xx yanıtı döndü";
        }
        return "uygulama logunda " + failure.errorLogs().size() + " hata kaydı var";
    }

    /** Alıntı, boşluk ve biçim işaretleri dışında dokümanda aynen geçmelidir. */
    private static boolean quotedFrom(RequirementsDocument requirements, String quote) {
        String normalizedQuote = normalized(quote);
        return normalizedQuote.length() >= SHORTEST_ACCEPTED_QUOTE
                && normalized(requirements.markdown()).contains(normalizedQuote);
    }

    private static String normalized(String text) {
        return text.replaceAll("[`*|\"“”'’]", "").replaceAll("\\s+", " ").strip().toLowerCase(java.util.Locale.ROOT);
    }

    private static Verdict verdictOf(String value) {
        try {
            return Verdict.valueOf(value);
        } catch (IllegalArgumentException | NullPointerException e) {
            return Verdict.INCONCLUSIVE;
        }
    }

    private static String text(JsonNode node, String field) {
        String value = Json.string(node, field);
        return value == null ? "" : value.strip();
    }

    private static JsonNode parseOrEmpty(String reply) {
        try {
            return Json.parse(reply);
        } catch (RuntimeException e) {
            return Json.MAPPER.createObjectNode();
        }
    }

    static String taskPrompt(RequirementsDocument requirements, List<ScenarioResult> failures, int currentYear) {
        StringBuilder blocks = new StringBuilder();
        for (ScenarioResult failure : failures) {
            blocks.append("\n## ").append(failure.scenario().id()).append(" — ").append(failure.scenario().title())
                    .append(" (gereksinim ").append(failure.scenario().requirementId()).append(")\n\n");
            int number = 0;
            for (StepResult step : failure.steps()) {
                number++;
                blocks.append("Adım ").append(number).append(": ").append(step.step().method()).append(' ')
                        .append(step.path()).append(step.passed() ? "  [geçti]" : "  [BAŞARISIZ]").append('\n');
                if (step.step().body() != null && !step.step().body().isBlank()) {
                    blocks.append("- İstek gövdesi: ").append(shorten(step.step().body())).append('\n');
                }
                blocks.append("- Beklenen: ").append(expectation(step.step())).append('\n');
                if (step.error() != null) {
                    blocks.append("- Gerçekleşen: ").append(step.error()).append('\n');
                } else {
                    blocks.append("- Gerçekleşen: HTTP ").append(step.status()).append('\n');
                    blocks.append("- Yanıt gövdesi: ").append(shorten(step.responseBody())).append('\n');
                }
                for (StepChecker.Check check : step.failedChecks()) {
                    blocks.append("- Karşılanmayan beklenti: ").append(check.name()).append(" — beklenen: ")
                            .append(check.expected()).append("; gerçekleşen: ").append(check.actual()).append('\n');
                }
            }
            if (failure.steps().size() < failure.scenario().steps().size()) {
                blocks.append("Kalan ").append(failure.scenario().steps().size() - failure.steps().size())
                        .append(" adım çalıştırılmadı.\n");
            }
            blocks.append("\nSenaryo sırasında yazılan uygulama logları:\n\n").append(logExcerpt(failure.logs()))
                    .append('\n');
        }
        return """
                # Görev

                Aşağıda bir uygulamanın gereksinim dokümanı ve uygulamaya karşı çalıştırılıp başarısız olan test \
                senaryoları var. HER başarısız senaryo için şunları bildir:

                - `scenarioId`: senaryonun kimliği, aynen.
                - `verdict`: `APPLICATION_DEFECT` (uygulamanın davranışı gereksinim dokümanına aykırı), \
                `SCENARIO_ERROR` (uygulamanın davranışı dokümana uygun, senaryonun beklentisi yanlış) ya da \
                `INCONCLUSIVE` (doküman bu durumu belirlemiyor ya da karar verilemiyor).
                - `cause`: olası neden. Loglarda istisna varsa hangi sınıfta ve satırda oluştuğunu, hangi girdinin \
                tetiklediğini yaz.
                - `evidence`: nedeni destekleyen, yanıttan ya da logdan aynen alınmış kısa alıntı.
                - `requirementQuote`: hükmün `SCENARIO_ERROR` ise uygulamanın davranışını haklı çıkaran cümleyi \
                gereksinim dokümanından AYNEN kopyala; başka hükümlerde null.
                - `suggestion`: ne düzeltilmeli (uygulamada ya da senaryoda), bir cümle.

                Senaryoların beklentileri gereksinim dokümanından otomatik üretildi ve yanlış olabilir. \
                Uygulama `5xx` yanıtı döndüyse ya da logunda hata kaydı varsa bu her zaman uygulama hatasıdır. \
                İstek gövdesindeki `{repeat:X:N}`, gönderilirken `X` karakterinin `N` kez yinelenmesiyle \
                değiştirilmiş demektir.

                # Bağlam

                İçinde bulunulan yıl: %d. Araç yaşı ve model yılı üst sınırı bu yıla göre hesaplanır; senaryolar \
                da bu yıla göre üretildi.

                # Başarısız senaryolar
                %s
                # Gereksinim dokümanı

                %s
                """.formatted(currentYear, blocks, requirements.markdown().strip());
    }

    private static String expectation(ScenarioStep step) {
        StringBuilder text = new StringBuilder(step.expectedStatus() == null ? "5xx değil" : "HTTP " + step.expectedStatus());
        if (step.expectedListingStatus() != null) {
            text.append(", ilan durumu ").append(step.expectedListingStatus());
        }
        if (step.expectedError() != null) {
            text.append(", hata kodu ").append(step.expectedError());
        }
        if (!step.mustHaveFindings().isEmpty()) {
            text.append(", bulunması gereken bulgular ").append(step.mustHaveFindings());
        }
        if (!step.mustNotHaveFindings().isEmpty()) {
            text.append(", bulunmaması gereken bulgular ").append(step.mustNotHaveFindings());
        }
        if (!step.bodyContains().isEmpty()) {
            text.append(", gövdede geçmesi gerekenler ").append(step.bodyContains());
        }
        if (!step.bodyNotContains().isEmpty()) {
            text.append(", gövdede geçmemesi gerekenler ").append(step.bodyNotContains());
        }
        return text.toString();
    }

    /** Hata ve uyarı kayıtları her zaman, bilgi kayıtlarından yalnızca sonuncular verilir. */
    public static String logExcerpt(List<LogEvent> logs) {
        if (logs.isEmpty()) {
            return "(log kaydı yok)\n";
        }
        List<LogEvent> important = logs.stream().filter(event -> !"INFO".equals(event.level())).toList();
        List<LogEvent> chosen = important.isEmpty() ? logs : important;
        StringBuilder text = new StringBuilder();
        int lines = 0;
        for (LogEvent event : chosen) {
            for (String line : event.formatted().lines().toList()) {
                if (lines == MAX_LOG_LINES) {
                    return text.append("... (log kısaltıldı)\n").toString();
                }
                text.append(line).append('\n');
                lines++;
            }
        }
        return text.toString();
    }

    private static String shorten(String text) {
        String singleLine = text.replaceAll("\\s+", " ").strip();
        return singleLine.length() <= LONGEST_BODY ? singleLine : singleLine.substring(0, LONGEST_BODY) + "…";
    }
}
