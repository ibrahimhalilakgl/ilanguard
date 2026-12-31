package com.ilanguard.aiagent;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Year;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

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

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.TestMethodOrder;

/**
 * Pipeline'ın "AI Agent Test" aşaması: {@code mvn verify -DskipUnitTests=true -Pai-agent}.
 *
 * <p>Gerçek dil modelini çağırdığı için birim ve entegrasyon aşamalarında çalışmaz; yalnızca {@code ai-agent}
 * profiliyle seçilir ve {@code GEMINI_API_KEY} ortam değişkenini gerektirir. Aşama şu durumlarda başarısız olur:
 * <ul>
 *   <li>dil modeline ulaşılamazsa (yeniden denemeler ve yedek modeller de yanıt vermezse),</li>
 *   <li>düzeltme turlarından sonra bile bir gereksinim için geçerli senaryo üretilemezse,</li>
 *   <li>eksik test analizi bir test koşulunu değerlendirmeden bırakırsa.</li>
 * </ul>
 * Bulunan eksik test durumları aşamayı başarısız kılmaz; raporda geliştiriciye sunulur.
 * Çıktılar {@code target/ai-agent} altına yazılır.
 */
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

    private final List<String> failures = new ArrayList<>();
    private RecordingLlmClient llm;
    private RequirementsDocument requirements;
    private TestInventory inventory;
    private ScenarioGeneration scenarios;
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

    @Test
    @Order(3)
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
        Files.writeString(OUTPUT.resolve("rapor.md"), AgentReport.markdown(requirements, inventory, scenarios, gaps,
                llm == null ? List.of() : llm.calls(), failures));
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
