package com.ilanguard.aiagent.report;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

import com.ilanguard.aiagent.execution.Diagnosis;
import com.ilanguard.aiagent.execution.FailureAnalyzer;
import com.ilanguard.aiagent.execution.ScenarioResult;
import com.ilanguard.aiagent.execution.ScenarioRun;
import com.ilanguard.aiagent.execution.ScenarioRun.Outcome;
import com.ilanguard.aiagent.execution.StepChecker;
import com.ilanguard.aiagent.execution.StepResult;
import com.ilanguard.aiagent.gaps.GapAnalysis;
import com.ilanguard.aiagent.gaps.GapAnalysis.Coverage;
import com.ilanguard.aiagent.gaps.GapAnalysis.ConditionCoverage;
import com.ilanguard.aiagent.gaps.GapAnalysis.RequirementCoverage;
import com.ilanguard.aiagent.inventory.TestInventory;
import com.ilanguard.aiagent.inventory.TestLevel;
import com.ilanguard.aiagent.llm.RecordingLlmClient;
import com.ilanguard.aiagent.requirements.Requirement;
import com.ilanguard.aiagent.requirements.RequirementsDocument;
import com.ilanguard.aiagent.scenario.Scenario;
import com.ilanguard.aiagent.scenario.ScenarioGeneration;
import com.ilanguard.aiagent.scenario.ScenarioStep;
import com.ilanguard.aiagent.scenario.ScenarioValidator;

/**
 * Ajanın çalışmasını okunabilir bir Markdown raporuna dönüştürür. Rapor pipeline koşusunun özet sayfasında
 * gösterilir ve artifact olarak saklanır. Tamamlanamayan adımlar ({@code null}) raporda "çalışmadı" olarak görünür.
 */
public final class AgentReport {

    private static final int LONGEST_BODY_IN_REPORT = 220;
    private static final Map<String, Integer> PRIORITY_ORDER = Map.of("HIGH", 0, "MEDIUM", 1, "LOW", 2);
    private static final Map<String, String> PRIORITY_LABELS = Map.of("HIGH", "Yüksek", "MEDIUM", "Orta", "LOW", "Düşük");
    private static final Map<String, String> LEVEL_LABELS =
            Map.of("UNIT", "Birim", "INTEGRATION", "Entegrasyon", "E2E", "Uçtan uca");

    private AgentReport() {
    }

    /**
     * @param scenarios senaryo üretimi tamamlanamadıysa {@code null}
     * @param run       senaryolar çalıştırılamadıysa {@code null}
     * @param gaps      eksik test analizi tamamlanamadıysa {@code null}
     * @param failures  aşamayı başarısız kılan nedenler; boşsa aşama başarılıdır
     */
    public static String markdown(RequirementsDocument requirements, TestInventory inventory,
                                  ScenarioGeneration scenarios, ScenarioRun run, GapAnalysis gaps,
                                  List<RecordingLlmClient.Call> calls, List<String> failures) {
        StringBuilder out = new StringBuilder();
        out.append("## 🤖 Yapay zekâ test ajanı\n\n");
        if (failures.isEmpty()) {
            out.append("**Sonuç: ✅ başarılı.** Her gereksinim için senaryo üretildi, senaryolar uygulamaya karşı ")
                    .append("çalıştırıldı ve mevcut testler gereksinimlerle karşılaştırıldı.\n\n");
        } else {
            out.append("**Sonuç: ❌ başarısız.**\n\n");
            failures.forEach(failure -> out.append("- ").append(failure.replace("\n", "\n  ")).append('\n'));
            out.append('\n');
        }
        summary(out, requirements, inventory, scenarios, run, gaps, calls);
        scenarios(out, requirements, scenarios);
        execution(out, run);
        gaps(out, gaps);
        calls(out, calls);
        return out.toString();
    }

    private static void summary(StringBuilder out, RequirementsDocument requirements, TestInventory inventory,
                                ScenarioGeneration scenarios, ScenarioRun run, GapAnalysis gaps,
                                List<RecordingLlmClient.Call> calls) {
        out.append("| | |\n|---|---|\n");
        out.append("| Analiz edilen gereksinim | ").append(requirements.requirements().size()).append(" |\n");
        out.append("| Üretilen senaryo | ");
        if (scenarios == null) {
            out.append("üretilemedi");
        } else {
            out.append(scenarios.scenarios().size())
                    .append(" (denetimden geçemeyip atılan: ").append(scenarios.rejected().size())
                    .append(", modele düzelttirme turu: ").append(scenarios.repairRounds()).append(')');
        }
        out.append(" |\n");
        out.append("| Çalıştırılan senaryo | ");
        if (run == null) {
            out.append("çalıştırılamadı");
        } else {
            out.append(run.results().size()).append(" — ").append(run.count(Outcome.PASSED)).append(" geçti, ")
                    .append(run.count(Outcome.DEFECT)).append(" uygulama hatası, ")
                    .append(run.count(Outcome.INCONCLUSIVE)).append(" belirsiz, ")
                    .append(run.count(Outcome.SCENARIO_ERROR)).append(" senaryo hatası");
        }
        out.append(" |\n");
        out.append("| İncelenen mevcut test yöntemi | ").append(inventory.tests().size()).append(" (")
                .append(inventory.count(TestLevel.UNIT)).append(" birim, ")
                .append(inventory.count(TestLevel.INTEGRATION)).append(" entegrasyon, ")
                .append(inventory.count(TestLevel.E2E)).append(" uçtan uca) |\n");
        out.append("| Gereksinim kapsamı | ");
        if (gaps == null) {
            out.append("değerlendirilemedi");
        } else {
            out.append(gaps.count(Coverage.FULL)).append(" tam, ").append(gaps.count(Coverage.PARTIAL))
                    .append(" kısmi, ").append(gaps.count(Coverage.NONE)).append(" yok — ")
                    .append(gaps.conditionCount()).append(" test koşulunun ").append(gaps.coveredConditionCount())
                    .append(" tanesini sınayan mevcut test gösterildi");
        }
        out.append(" |\n");
        out.append("| Mevcut testlerde eksik kalan test durumu | ")
                .append(gaps == null ? "–" : gaps.uncoveredConditionCount()).append(" |\n");
        long seconds = calls.stream().mapToLong(RecordingLlmClient.Call::durationMs).sum() / 1000;
        String models = calls.stream().filter(call -> !call.failed()).map(RecordingLlmClient.Call::model)
                .distinct().collect(Collectors.joining(", "));
        out.append("| Dil modeli | ").append(models.isEmpty() ? "yanıt alınamadı" : models).append(" — ")
                .append(calls.size()).append(" çağrı, bekleme ve yeniden denemelerle ").append(seconds)
                .append(" sn |\n\n");
    }

    private static void scenarios(StringBuilder out, RequirementsDocument requirements, ScenarioGeneration generation) {
        out.append("### 1. Gereksinim analizi ve üretilen senaryolar\n\n");
        if (generation == null) {
            out.append("Bu adım tamamlanamadı.\n\n");
            return;
        }
        out.append("Model her gereksinimin test koşullarını çıkardı ve bunları çalıştırılabilir senaryolara ")
                .append("dönüştürdü. Her senaryo kodla denetlendi: gereksinim kimliği, bulgu kodları, ilan durumları ")
                .append("ve hata kodları gereksinim dokümanında tanımlı olmalı; istek adresi izin verilenlerden biri ")
                .append("olmalı.\n\n");
        out.append("| Gereksinim | Test koşulu | Senaryo | Teknikler |\n|---|---|---|---|\n");
        for (Requirement requirement : requirements.requirements()) {
            List<Scenario> scenarios = generation.scenariosFor(requirement.id());
            String techniques = scenarios.stream().map(scenario -> ScenarioValidator.TECHNIQUES.get(scenario.technique()))
                    .distinct().collect(Collectors.joining(", "));
            out.append("| ").append(requirement.id())
                    .append(" | ").append(generation.conditions().getOrDefault(requirement.id(), List.of()).size())
                    .append(" | ").append(scenarios.isEmpty() ? "❌ 0" : scenarios.size())
                    .append(" | ").append(techniques).append(" |\n");
        }
        out.append('\n');
        if (!generation.rejected().isEmpty()) {
            out.append("**Denetimden geçemeyip atılan senaryolar**\n\n");
            for (ScenarioGeneration.Rejected rejected : generation.rejected()) {
                out.append("- ").append(cell(rejected.requirementId() + " — " + rejected.title())).append(": ")
                        .append(cell(String.join("; ", rejected.problems()))).append('\n');
            }
            out.append('\n');
        }

        out.append("<details>\n<summary>Test koşulları ve senaryoların tamamı</summary>\n\n");
        for (Requirement requirement : requirements.requirements()) {
            out.append("#### ").append(requirement.id()).append("\n\n");
            out.append("> ").append(requirement.text()).append("\n\n");
            List<String> conditions = generation.conditions().getOrDefault(requirement.id(), List.of());
            if (!conditions.isEmpty()) {
                out.append("Test koşulları:\n\n");
                conditions.forEach(condition -> out.append("- ").append(inline(condition)).append('\n'));
                out.append('\n');
            }
            List<Scenario> scenarios = generation.scenariosFor(requirement.id());
            if (!scenarios.isEmpty()) {
                out.append("| Senaryo | Teknik | Adımlar ve beklenen sonuç |\n|---|---|---|\n");
                for (Scenario scenario : scenarios) {
                    out.append("| **").append(scenario.id()).append("** ").append(cell(scenario.title()))
                            .append(" | ").append(ScenarioValidator.TECHNIQUES.get(scenario.technique()))
                            .append(" | ").append(steps(scenario)).append(" |\n");
                }
                out.append('\n');
            }
        }
        out.append("</details>\n\n");
    }

    private static String steps(Scenario scenario) {
        StringBuilder text = new StringBuilder();
        int number = 0;
        for (ScenarioStep step : scenario.steps()) {
            number++;
            if (number > 1) {
                text.append("<br>");
            }
            text.append(number).append(". ").append(code(step.method() + " " + step.path()));
            if (step.body() != null && !step.body().isBlank()) {
                text.append(' ').append(code(shorten(step.body())));
            }
            text.append(" → ").append(cell(expectation(step)));
        }
        return text.toString();
    }

    private static String expectation(ScenarioStep step) {
        StringBuilder text = new StringBuilder();
        text.append(step.expectedStatus() == null ? "5xx değil" : "HTTP " + step.expectedStatus());
        if (step.expectedListingStatus() != null) {
            text.append(", durum ").append(step.expectedListingStatus());
        }
        if (step.expectedError() != null) {
            text.append(", hata ").append(step.expectedError());
        }
        if (!step.mustHaveFindings().isEmpty()) {
            text.append(", bulgu var: ").append(String.join(", ", step.mustHaveFindings()));
        }
        if (!step.mustNotHaveFindings().isEmpty()) {
            text.append(", bulgu yok: ").append(String.join(", ", step.mustNotHaveFindings()));
        }
        if (!step.bodyContains().isEmpty()) {
            text.append(", gövdede var: ").append(quoted(step.bodyContains()));
        }
        if (!step.bodyNotContains().isEmpty()) {
            text.append(", gövdede yok: ").append(quoted(step.bodyNotContains()));
        }
        return text.toString();
    }

    private static void execution(StringBuilder out, ScenarioRun run) {
        out.append("### 2. Senaryoların çalıştırılması\n\n");
        if (run == null) {
            out.append("Bu adım tamamlanamadı.\n\n");
            return;
        }
        out.append("Üretilen senaryolar, gerçek bir PostgreSQL ile ayağa kaldırılan uygulamaya karşı çalıştırıldı. ")
                .append("Bir senaryonun geçip geçmediğine dil modeli değil kod karar verir: her adımda durum kodu, ")
                .append("ilan durumu, bulgular ve yanıt gövdesi beklentiyle karşılaştırılır; ayrıca hiçbir yanıtın ")
                .append("5xx olmadığı ve senaryo sırasında uygulama logunda hata bulunmadığı denetlenir.\n\n");
        out.append("| Sonuç | Senaryo | Aşamaya etkisi |\n|---|---|---|\n");
        out.append("| ✅ Geçti | ").append(run.count(Outcome.PASSED)).append(" | – |\n");
        out.append("| ❌ Uygulama hatası | ").append(run.count(Outcome.DEFECT))
                .append(" | Aşamayı başarısız kılar |\n");
        out.append("| ❓ Belirsiz | ").append(run.count(Outcome.INCONCLUSIVE))
                .append(" | Aşamayı başarısız kılar |\n");
        out.append("| ⚠️ Senaryo hatası | ").append(run.count(Outcome.SCENARIO_ERROR))
                .append(" | Aşamayı başarısız kılmaz: uygulama doğru, modelin ürettiği beklenti yanlış |\n\n");

        List<ScenarioResult> notPassed = run.notPassed();
        if (!notPassed.isEmpty()) {
            out.append("#### Geçemeyen senaryolar\n\n");
            out.append("Her biri için dil modeli isteği, yanıtı ve senaryo sırasındaki uygulama loglarını inceleyip ")
                    .append("olası nedeni değerlendirdi. 5xx yanıtı ya da logda hata varsa sonuç modelin görüşünden ")
                    .append("bağımsız olarak uygulama hatasıdır; \"senaryo hatası\" hükmü ise ancak model dayandığı ")
                    .append("cümleyi gereksinim dokümanından aynen gösterebildiyse kabul edilir.\n\n");
            for (ScenarioResult result : notPassed) {
                failure(out, result, run.outcomeOf(result), run.diagnoses().get(result.scenario().id()));
            }
        }

        out.append("<details>\n<summary>Çalıştırılan senaryoların tamamı</summary>\n\n");
        out.append("| Senaryo | Gereksinim | Sonuç | Adım | Süre |\n|---|---|---|---|---|\n");
        for (ScenarioResult result : run.results()) {
            Outcome outcome = run.outcomeOf(result);
            out.append("| **").append(result.scenario().id()).append("** ").append(cell(result.scenario().title()))
                    .append(" | ").append(result.scenario().requirementId())
                    .append(" | ").append(outcome.icon()).append(' ').append(outcome.label())
                    .append(" | ").append(result.steps().size()).append(" / ").append(result.scenario().steps().size())
                    .append(" | ").append(result.durationMs()).append(" ms |\n");
        }
        out.append("\n</details>\n\n");
    }

    private static void failure(StringBuilder out, ScenarioResult result, Outcome outcome, Diagnosis diagnosis) {
        out.append("**").append(outcome.icon()).append(' ').append(result.scenario().id()).append(" — ")
                .append(inline(result.scenario().title())).append("** · gereksinim ")
                .append(result.scenario().requirementId()).append(" · ").append(outcome.label()).append("\n\n");
        out.append("| | |\n|---|---|\n");
        int failedStep = result.failedStepNumber();
        if (failedStep == 0) {
            out.append("| Beklentiler | Hepsi karşılandı; senaryo yalnızca uygulama logundaki hata yüzünden geçemedi |\n");
        } else {
            StepResult step = result.steps().get(failedStep - 1);
            out.append("| Başarısız adım | ").append(failedStep).append(". ")
                    .append(code(step.step().method() + " " + step.path()));
            if (step.step().body() != null && !step.step().body().isBlank()) {
                out.append(' ').append(code(shorten(step.step().body())));
            }
            out.append(" |\n");
            out.append("| Beklenen | ").append(cell(expectation(step.step()))).append(" |\n");
            out.append("| Gerçekleşen | ");
            if (step.error() != null) {
                out.append(cell(step.error()));
            } else {
                out.append("HTTP ").append(step.status()).append(' ').append(code(shorten(step.responseBody())));
            }
            out.append(" |\n");
            for (StepChecker.Check check : step.failedChecks()) {
                out.append("| Karşılanmayan beklenti | ").append(cell(check.name() + " — beklenen: " + check.expected()
                        + "; gerçekleşen: " + check.actual())).append(" |\n");
            }
        }
        if (!result.errorLogs().isEmpty()) {
            out.append("| Logdaki hata | ").append(result.errorLogs().size()).append(" kayıt; ilki: ")
                    .append(cell(shorten(result.errorLogs().getFirst().message()))).append(" |\n");
        }
        if (diagnosis != null) {
            row(out, "Olası neden (model)", diagnosis.cause());
            row(out, "Kanıt (model)", diagnosis.evidence());
            row(out, "Dayanılan gereksinim", diagnosis.requirementQuote());
            row(out, "Öneri (model)", diagnosis.suggestion());
            row(out, "Kodun notu", diagnosis.note());
        }
        out.append('\n');
        if (!result.logs().isEmpty()) {
            out.append("<details>\n<summary>Senaryo sırasındaki uygulama logları</summary>\n\n```text\n")
                    .append(FailureAnalyzer.logExcerpt(result.logs()).replace("```", "~~~"))
                    .append("```\n\n</details>\n\n");
        }
    }

    private static void row(StringBuilder out, String name, String value) {
        if (value != null && !value.isBlank()) {
            out.append("| ").append(name).append(" | ").append(cell(value)).append(" |\n");
        }
    }

    private static void gaps(StringBuilder out, GapAnalysis analysis) {
        out.append("### 3. Eksik test analizi\n\n");
        if (analysis == null) {
            out.append("Bu adım tamamlanamadı.\n\n");
            return;
        }
        out.append("Model, gereksinim analizinde çıkarılan her test koşulu için mevcut testlerin kaynak koduna baktı: ")
                .append("koşulu sınayan testi gösterdi ya da sınanmadığını gerekçesiyle bildirdi. Gösterilen her test ")
                .append("depodaki testlere karşı denetlendi; gerçek bir test gösterilemeyen koşul kapsanmamış sayıldı. ")
                .append("Kapsamı model değil kod hesaplar.\n\n");
        out.append("| Gereksinim | Kapsam | Kapsanan koşul | Kanıt gösterilen test | Adında kimliği geçen test |\n")
                .append("|---|---|---|---|---|\n");
        for (RequirementCoverage requirement : analysis.requirements()) {
            out.append("| ").append(requirement.requirementId())
                    .append(" | ").append(icon(requirement.coverage())).append(' ').append(requirement.coverage().label())
                    .append(" | ").append(requirement.coveredCount()).append(" / ").append(requirement.conditions().size())
                    .append(" | ").append(requirement.coveringTests().size())
                    .append(" | ").append(requirement.taggedTests().size()).append(" |\n");
        }
        out.append('\n');

        List<ConditionCoverage> uncovered = analysis.requirements().stream()
                .flatMap(requirement -> requirement.uncovered().stream())
                .sorted(Comparator.comparing(condition -> PRIORITY_ORDER.get(condition.priority())))
                .toList();
        if (uncovered.isEmpty()) {
            out.append("Test koşullarının tümü için onu sınayan bir test gösterildi; eksik test durumu bulunmadı.\n\n");
        } else {
            out.append("**Mevcut testlerde eksik kalan test durumları** (öncelik sırasıyla)\n\n");
            out.append("| Öncelik | Koşul | Eksik test durumu | Önerilen katman | Gerekçe |\n|---|---|---|---|---|\n");
            for (ConditionCoverage condition : uncovered) {
                out.append("| ").append(PRIORITY_LABELS.get(condition.priority()))
                        .append(" | ").append(condition.id())
                        .append(" | ").append(cell(condition.text()))
                        .append(" | ").append(condition.level() == null ? "–" : LEVEL_LABELS.get(condition.level()))
                        .append(" | ").append(cell(condition.explanation())).append(" |\n");
            }
            out.append('\n');
        }

        List<String> problems = new ArrayList<>();
        analysis.inventedReferences().forEach(reference ->
                problems.add("Depoda bulunmayan teste atıf (ayıklandı): " + code(reference)));
        for (RequirementCoverage requirement : analysis.requirements()) {
            requirement.conditions().stream().filter(condition -> condition.note() != null)
                    .forEach(condition -> problems.add(condition.id() + ": " + condition.note()));
            requirement.notes().forEach(note -> problems.add(requirement.requirementId() + ": " + note));
        }
        if (!problems.isEmpty()) {
            out.append("**Kodun modelin yanıtında bulduğu sorunlar**\n\n");
            problems.forEach(problem -> out.append("- ").append(problem).append('\n'));
            out.append('\n');
        }

        out.append("<details>\n<summary>Koşul bazında kapsam ve kanıt gösterilen testler</summary>\n\n");
        for (RequirementCoverage requirement : analysis.requirements()) {
            out.append("#### ").append(requirement.requirementId()).append("\n\n");
            for (ConditionCoverage condition : requirement.conditions()) {
                out.append("- ").append(condition.covered() ? "✅" : "❌").append(" **").append(condition.id())
                        .append("** ").append(inline(condition.text()));
                if (condition.covered()) {
                    out.append(" — ").append(condition.coveredBy().stream()
                            .map(reference -> "`" + reference + "`").collect(Collectors.joining(", ")));
                }
                if (!condition.explanation().isBlank()) {
                    out.append("<br>").append(inline(condition.explanation()));
                }
                out.append('\n');
            }
            out.append('\n');
        }
        out.append("</details>\n\n");
    }

    private static void calls(StringBuilder out, List<RecordingLlmClient.Call> calls) {
        out.append("### 4. Dil modeli çağrıları\n\n");
        if (calls.isEmpty()) {
            out.append("Model çağrılmadı.\n");
            return;
        }
        out.append("| # | Adım | Model | Süre | Girdi token | Çıktı token | Akıl yürütme token |\n")
                .append("|---|---|---|---|---|---|---|\n");
        int number = 0;
        for (RecordingLlmClient.Call call : calls) {
            number++;
            out.append("| ").append(number).append(" | ").append(call.label())
                    .append(" | ").append(call.failed() ? "❌ yanıt alınamadı" : call.model())
                    .append(" | ").append(String.format(Locale.ROOT, "%.1f sn", call.durationMs() / 1000.0))
                    .append(" | ").append(call.promptTokens())
                    .append(" | ").append(call.outputTokens())
                    .append(" | ").append(call.thinkingTokens()).append(" |\n");
        }
        out.append("\nModele gönderilen istekler ve alınan yanıtlar artifact içindeki `model-kayitlari` klasöründedir.\n");
    }

    private static String icon(Coverage coverage) {
        return switch (coverage) {
            case FULL -> "✅";
            case PARTIAL -> "🟡";
            case NONE -> "❌";
        };
    }

    private static String quoted(List<String> values) {
        return values.stream().map(value -> "\"" + shorten(value) + "\"").collect(Collectors.joining(", "));
    }

    private static String shorten(String text) {
        String singleLine = text.replaceAll("\\s+", " ").strip();
        return singleLine.length() <= LONGEST_BODY_IN_REPORT
                ? singleLine
                : singleLine.substring(0, LONGEST_BODY_IN_REPORT) + "… (" + singleLine.length() + " karakter)";
    }

    /** Modelden gelen, tablo dışında gösterilecek metin: tek satıra indirilir, HTML olarak yorumlanamaz. */
    static String inline(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replaceAll("\\s+", " ").strip();
    }

    /** Tablo hücresine konacak metin: ayrıca sütun ayırıcısı etkisizleştirilir. */
    static String cell(String text) {
        return inline(text).replace("|", "\\|");
    }

    private static String code(String text) {
        return "<code>" + cell(text) + "</code>";
    }
}
