package com.ilanguard.aiagent;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.DynamicTest.dynamicTest;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Year;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import com.ilanguard.aiagent.execution.Diagnosis;
import com.ilanguard.aiagent.execution.FailureAnalyzer;
import com.ilanguard.aiagent.execution.LogCapture;
import com.ilanguard.aiagent.execution.ScenarioExecutor;
import com.ilanguard.aiagent.execution.ScenarioResult;
import com.ilanguard.aiagent.execution.ScenarioRun;
import com.ilanguard.aiagent.execution.ScenarioRun.Outcome;
import com.ilanguard.aiagent.execution.StepChecker;
import com.ilanguard.aiagent.execution.StepResult;
import com.ilanguard.aiagent.gaps.GapAnalysis;
import com.ilanguard.aiagent.gaps.GapAnalyzer;
import com.ilanguard.aiagent.inventory.TestInventory;
import com.ilanguard.aiagent.llm.GeminiClient;
import com.ilanguard.aiagent.llm.RecordingLlmClient;
import com.ilanguard.aiagent.report.AgentReport;
import com.ilanguard.aiagent.requirements.RequirementsDocument;
import com.ilanguard.aiagent.scenario.ScenarioGeneration;
import com.ilanguard.aiagent.scenario.ScenarioGenerator;
import com.ilanguard.aiagent.support.Json;
import com.ilanguard.support.PostgresTestConfig;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

/**
 * Pipeline'ın "AI Agent Test" aşaması: {@code mvn verify -DskipUnitTests=true -Pai-agent}.
 *
 * <p>Uygulamayı gerçek bir web sunucusu ve gerçek bir PostgreSQL ile ayağa kaldırır, sonra ajanı çalıştırır:
 * gereksinimlerden senaryo üretir, senaryoları uygulamaya karşı çalıştırır, başarısızlıkları loglarla birlikte
 * dil modeline inceletir ve mevcut testlerdeki eksikleri belirler. Gerçek dil modelini çağırdığı için yalnızca
 * {@code ai-agent} profiliyle seçilir ve {@code GEMINI_API_KEY} ortam değişkenini gerektirir.
 *
 * <p>Aşama şu durumlarda başarısız olur:
 * <ul>
 *   <li>dil modeline ulaşılamazsa (yeniden denemeler ve yedek modeller de yanıt vermezse),</li>
 *   <li>düzeltme turlarından sonra bile bir gereksinim için geçerli senaryo üretilemezse,</li>
 *   <li>bir senaryo uygulamada hata ortaya çıkarırsa: {@code 5xx} yanıtı, logda hata ya da dil modelinin
 *       uygulama hatası saydığı (ya da karar veremediği) bir beklenti uyuşmazlığı,</li>
 *   <li>eksik test analizi bir test koşulunu değerlendirmeden bırakırsa.</li>
 * </ul>
 * Beklentisi yanlış üretilmiş senaryolar ("senaryo hatası") ve bulunan eksik test durumları aşamayı başarısız
 * kılmaz; raporda geliştiriciye sunulur. Çıktılar {@code target/ai-agent} altına yazılır.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(PostgresTestConfig.class)
@DisplayName("Yapay zekâ test ajanı")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class AiTestAgentRun {

    private static final Path REQUIREMENTS_FILE = Path.of("docs", "gereksinimler.md");
    private static final Path SAMPLE_DATA_FILE =
            Path.of("src", "main", "resources", "db", "migration", "V2__ornek_veriler.sql");
    private static final Path TEST_SOURCES = Path.of("src", "test", "java");
    private static final Path OUTPUT = Path.of("target", "ai-agent");

    /** Ajanın kendi testleri uygulamanın gereksinimlerini sınamaz; envantere alınmaz. */
    private static final String AGENT_PACKAGE = "com/ilanguard/aiagent";

    /** Uygulamanın kuralları değerlendirirken kullandığı saat dilimi. */
    private static final ZoneId APPLICATION_ZONE = ZoneId.of("Europe/Istanbul");

    @Value("${local.server.port}")
    private int port;

    private final List<String> failures = new ArrayList<>();
    private RecordingLlmClient llm;
    private RequirementsDocument requirements;
    private TestInventory inventory;
    private ScenarioGeneration scenarios;
    private ScenarioRun run;
    private GapAnalysis gaps;

    @BeforeAll
    void readInputs() throws IOException {
        deleteRecursively(OUTPUT);
        Files.createDirectories(OUTPUT);
        requirements = RequirementsDocument.read(REQUIREMENTS_FILE);
        inventory = TestInventory.scan(TEST_SOURCES, AGENT_PACKAGE);
    }

    @Test
    @Order(1)
    @DisplayName("Girdiler: gereksinim dokümanı ve mevcut testler okundu, dil modeli yapılandırıldı")
    void inputsAreAvailable() {
        guarded("Girdiler", () -> {
            assertThat(requirements.requirements()).as("dokümandaki gereksinimler").isNotEmpty();
            assertThat(inventory.tests()).as("depodaki testler").isNotEmpty();
            llm = new RecordingLlmClient(GeminiClient.fromEnvironment(System.out::println),
                    OUTPUT.resolve("model-kayitlari"));
        });
    }

    @Test
    @Order(2)
    @DisplayName("Gereksinim analizi: her gereksinim için çalıştırılabilir test senaryosu üretildi")
    void generatesScenariosForEveryRequirement() {
        guarded("Senaryo üretimi", () -> {
            assertThat(llm).as("dil modeli istemcisi").isNotNull();
            int currentYear = Year.now(APPLICATION_ZONE).getValue();

            scenarios = new ScenarioGenerator(llm)
                    .generate(requirements, Files.readString(SAMPLE_DATA_FILE), currentYear);

            Files.writeString(OUTPUT.resolve("senaryolar.json"), Json.pretty(scenarios));
            assertThat(scenarios.uncoveredRequirements())
                    .as("düzeltme turlarından sonra da geçerli senaryosu olmayan gereksinimler")
                    .isEmpty();
        });
    }

    /**
     * Senaryo çalıştırma: üretilen senaryolar uygulamaya karşı çalıştırılır. Her senaryo raporda ayrı bir test
     * olarak görünür ("Senaryo S-K3.2-01 · ..."): geçen senaryo başarılı, uygulama hatası ya da belirsiz sonuç
     * başarısız, beklentisi yanlış üretilmiş senaryo ise "atlandı" olarak.
     */
    @TestFactory
    @Order(3)
    @DisplayName("Senaryo")
    Stream<DynamicTest> runsScenariosAgainstTheApplication() {
        guarded("Senaryo çalıştırma", () -> {
            assertThat(scenarios).as("üretilen senaryolar").isNotNull();
            assertThat(scenarios.scenarios()).as("üretilen senaryolar").isNotEmpty();

            List<ScenarioResult> results;
            try (LogCapture logs = LogCapture.attach()) {
                results = new ScenarioExecutor("http://localhost:" + port, logs).executeAll(scenarios.scenarios());
            }
            List<ScenarioResult> notPassed = results.stream().filter(result -> !result.passed()).toList();
            Map<String, Diagnosis> diagnoses = new FailureAnalyzer(llm)
                    .analyze(requirements, notPassed, Year.now(APPLICATION_ZONE).getValue());
            run = new ScenarioRun(results, diagnoses);
            Files.writeString(OUTPUT.resolve("calistirma-sonuclari.json"), Json.pretty(run));
        });
        if (run.failsTheStage()) {
            failures.add("Senaryo çalıştırma: " + run.count(Outcome.DEFECT) + " senaryo uygulama hatası buldu, "
                    + run.count(Outcome.INCONCLUSIVE) + " senaryonun sonucu belirsiz: "
                    + run.results().stream().filter(result -> run.outcomeOf(result).failsTheStage())
                            .map(result -> result.scenario().id()).collect(Collectors.joining(", ")));
        }
        return run.results().stream().map(result -> dynamicTest(
                result.scenario().id() + " · " + result.scenario().title(), () -> report(result)));
    }

    private void report(ScenarioResult result) {
        Outcome outcome = run.outcomeOf(result);
        if (outcome == Outcome.PASSED) {
            return;
        }
        String message = outcome.label() + ": " + describe(result, run.diagnoses().get(result.scenario().id()));
        if (outcome == Outcome.SCENARIO_ERROR) {
            Assumptions.abort(message);
        }
        Assertions.fail(message);
    }

    private static String describe(ScenarioResult result, Diagnosis diagnosis) {
        StringBuilder text = new StringBuilder();
        int failedStep = result.failedStepNumber();
        if (failedStep > 0) {
            StepResult step = result.steps().get(failedStep - 1);
            text.append("adım ").append(failedStep).append(" (").append(step.step().method()).append(' ')
                    .append(step.path()).append(")");
            if (step.error() != null) {
                text.append(" – ").append(step.error());
            }
            for (StepChecker.Check check : step.failedChecks()) {
                text.append(" – ").append(check.name()).append(": beklenen ").append(check.expected())
                        .append(", gerçekleşen ").append(check.actual());
            }
        }
        if (!result.errorLogs().isEmpty()) {
            text.append(text.isEmpty() ? "" : " – ").append("uygulama logunda ").append(result.errorLogs().size())
                    .append(" hata kaydı");
        }
        if (diagnosis != null && !diagnosis.cause().isBlank()) {
            text.append(". Olası neden: ").append(diagnosis.cause());
        }
        return text.toString();
    }

    @Test
    @Order(4)
    @DisplayName("Eksik test analizi: mevcut testler her test koşuluyla karşılaştırıldı")
    void comparesExistingTestsWithEveryRequirement() {
        guarded("Eksik test analizi", () -> {
            assertThat(llm).as("dil modeli istemcisi").isNotNull();

            gaps = new GapAnalyzer(llm).analyze(requirements,
                    scenarios == null ? Map.of() : scenarios.conditions(), inventory);

            Files.writeString(OUTPUT.resolve("eksik-test-analizi.json"), Json.pretty(gaps));
            assertThat(gaps.unanalyzedConditions())
                    .as("modelin değerlendirmeden bıraktığı test koşulları")
                    .isEmpty();
        });
    }

    @AfterAll
    void writeReport() throws IOException {
        Files.writeString(OUTPUT.resolve("rapor.md"), AgentReport.markdown(requirements, inventory, scenarios, run,
                gaps, llm == null ? List.of() : llm.calls(), failures));
    }

    /** Önceki koşudan kalan çıktılar yeni koşunun raporuna karışmasın. */
    private static void deleteRecursively(Path directory) throws IOException {
        if (!Files.exists(directory)) {
            return;
        }
        try (Stream<Path> paths = Files.walk(directory)) {
            for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) {
                Files.delete(path);
            }
        }
    }

    private interface Step {
        void run() throws Exception;
    }

    /** Adımı çalıştırır; başarısız olursa nedeni rapora girsin diye kaydeder ve hatayı yeniden fırlatır. */
    private void guarded(String name, Step step) {
        try {
            step.run();
        } catch (AssertionError | RuntimeException e) {
            failures.add(name + ": " + e.getMessage());
            throw e;
        } catch (Exception e) {
            failures.add(name + ": " + e);
            throw new IllegalStateException(e);
        }
    }
}
