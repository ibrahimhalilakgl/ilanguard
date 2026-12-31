package com.ilanguard.aiagent.gaps;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import com.ilanguard.aiagent.gaps.GapAnalysis.ConditionCoverage;
import com.ilanguard.aiagent.gaps.GapAnalysis.Coverage;
import com.ilanguard.aiagent.gaps.GapAnalysis.RequirementCoverage;
import com.ilanguard.aiagent.inventory.TestInventory;
import com.ilanguard.aiagent.llm.LlmRequest;
import com.ilanguard.aiagent.llm.ScriptedLlmClient;
import com.ilanguard.aiagent.requirements.RequirementsDocument;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Analizci, sahte bir dil modeli ve geçici bir klasördeki küçük bir test ağacıyla sınanır. */
@DisplayName("Eksik test analizcisi")
class GapAnalyzerTest {

    private static final RequirementsDocument REQUIREMENTS = RequirementsDocument.parse("""
            ### K3 – Fiyat anomali tespiti
            | Kimlik | Kural | Bulgu | Düzey |
            |---|---|---|---|
            | K3.2 | Fiyat, referansın %65'inden düşükse şüphelidir. | `PRICE_SUSPICIOUSLY_LOW` | UYARI |
            ## 5. Admin kararı
            | Kimlik | Kural |
            |---|---|
            | A1 | Admin şüpheli ilanı onaylayabilir. |
            """);

    /** K3.2'nin iki koşulu var; A1'in koşulu yok, kendi metni tek koşul olarak kullanılır. */
    private static final Map<String, List<String>> CONDITIONS = Map.of(
            "K3.2", List.of("Fiyat referansın %65'inin altındaysa uyarı üretilir.",
                    "Fiyat tam %65 ise uyarı üretilmez."));

    private static final String BOUNDARY_TEST = "FiyatTest#classifiesLowerBoundary";
    private static final String API_TEST = "IlanApiIT#suspiciousPriceIsFlagged";

    @TempDir
    Path sourceRoot;

    private TestInventory inventory;

    @BeforeEach
    void createTestTree() throws IOException {
        Path directory = Files.createDirectories(sourceRoot.resolve("com/ornek"));
        Files.writeString(directory.resolve("FiyatTest.java"), """
                class FiyatTest {
                    @ParameterizedTest
                    @CsvSource({"650000, NORMAL", "649999.99, SUSPICIOUSLY_LOW"})
                    @DisplayName("Alt sınır doğru sınıflandırılır")
                    void classifiesLowerBoundary(String price, String verdict) {
                    }
                }
                """);
        Files.writeString(directory.resolve("IlanApiIT.java"), """
                class IlanApiIT {
                    @Test
                    @DisplayName("K3: Şüpheli fiyatlı ilan incelemeye düşer")
                    void suspiciousPriceIsFlagged() {
                    }
                }
                """);
        inventory = TestInventory.scan(sourceRoot);
    }

    @Test
    @DisplayName("Koşullar numaralanır; kapsam, modelin gösterdiği gerçek testlerden kodla hesaplanır")
    void coverageIsComputedFromVerifiedReferences() {
        ScriptedLlmClient llm = new ScriptedLlmClient(reply(
                covered("K3.2-1", BOUNDARY_TEST, API_TEST),
                covered("K3.2-2", BOUNDARY_TEST),
                uncovered("A1-1", "INTEGRATION", "HIGH")));

        GapAnalysis analysis = new GapAnalyzer(llm).analyze(REQUIREMENTS, CONDITIONS, inventory);

        assertThat(analysis.complete()).isTrue();
        assertThat(analysis.repairRounds()).isZero();
        assertThat(analysis.inventedReferences()).isEmpty();
        assertThat(analysis.requirements()).extracting(RequirementCoverage::requirementId).containsExactly("K3.2", "A1");

        RequirementCoverage price = analysis.requirements().get(0);
        assertThat(price.coverage()).isEqualTo(Coverage.FULL);
        assertThat(price.conditions()).extracting(ConditionCoverage::id).containsExactly("K3.2-1", "K3.2-2");
        assertThat(price.conditions().get(1).text()).isEqualTo("Fiyat tam %65 ise uyarı üretilmez.");
        assertThat(price.coveringTests()).containsExactly(BOUNDARY_TEST, API_TEST);

        RequirementCoverage admin = analysis.requirements().get(1);
        assertThat(admin.coverage()).isEqualTo(Coverage.NONE);
        assertThat(admin.uncovered()).singleElement().satisfies(condition -> {
            assertThat(condition.id()).isEqualTo("A1-1");
            assertThat(condition.text()).isEqualTo("Admin şüpheli ilanı onaylayabilir.");
            assertThat(condition.level()).isEqualTo("INTEGRATION");
            assertThat(condition.priority()).isEqualTo("HIGH");
            assertThat(condition.explanation()).isEqualTo("Bu koşulu sınayan test yok.");
            assertThat(condition.note()).isNull();
        });

        assertThat(analysis.count(Coverage.FULL)).isEqualTo(1);
        assertThat(analysis.conditionCount()).isEqualTo(3);
        assertThat(analysis.uncoveredConditionCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("Koşulların bir kısmı kapsanıyorsa kapsam kısmidir")
    void partialCoverage() {
        ScriptedLlmClient llm = new ScriptedLlmClient(reply(
                covered("K3.2-1", API_TEST), uncovered("K3.2-2", "UNIT", "MEDIUM"), covered("A1-1", API_TEST)));

        GapAnalysis analysis = new GapAnalyzer(llm).analyze(REQUIREMENTS, CONDITIONS, inventory);

        assertThat(analysis.requirements()).extracting(RequirementCoverage::coverage)
                .containsExactly(Coverage.PARTIAL, Coverage.FULL);
        assertThat(analysis.requirements().getFirst().coveredCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("İstek, numaralı koşulları, geçerli test atıflarını, dokümanı ve testlerin kaynak kodunu modele verir")
    void promptCarriesConditionsReferencesAndSources() {
        ScriptedLlmClient llm = new ScriptedLlmClient(reply(), reply(), reply());

        new GapAnalyzer(llm).analyze(REQUIREMENTS, CONDITIONS, inventory);

        LlmRequest request = llm.requests().getFirst();
        assertThat(request.label()).isEqualTo("eksik-test-analizi");
        assertThat(request.prompt())
                .contains("## K3.2\n- K3.2-1: Fiyat referansın %65'inin altındaysa uyarı üretilir.\n- K3.2-2: Fiyat tam")
                .contains("## A1\n- A1-1: Admin şüpheli ilanı onaylayabilir.")
                .contains("- FiyatTest#classifiesLowerBoundary  [UNIT] Alt sınır doğru sınıflandırılır")
                .contains("=== IlanApiIT [INTEGRATION] com/ornek/IlanApiIT.java ===")
                .contains("@CsvSource({\"650000, NORMAL\", \"649999.99, SUSPICIOUSLY_LOW\"})")
                .contains("| A1 | Admin şüpheli ilanı onaylayabilir. |");
    }

    @Test
    @DisplayName("Kanıt zorunludur: model yalnızca depoda olmayan testleri gösterirse koşul kapsanmamış sayılır")
    void coverageClaimWithoutARealTestIsNotAccepted() {
        ScriptedLlmClient llm = new ScriptedLlmClient(reply(
                covered("K3.2-1", BOUNDARY_TEST, "FiyatTest#olmayanTest"),
                covered("K3.2-2", "HayalEdilenTest#herSeyiSinar"),
                covered("A1-1")));

        GapAnalysis analysis = new GapAnalyzer(llm).analyze(REQUIREMENTS, CONDITIONS, inventory);

        assertThat(analysis.inventedReferences())
                .containsExactly("K3.2-1: FiyatTest#olmayanTest", "K3.2-2: HayalEdilenTest#herSeyiSinar");
        ConditionCoverage partlyInvented = analysis.requirements().get(0).conditions().get(0);
        assertThat(partlyInvented.covered()).isTrue();
        assertThat(partlyInvented.coveredBy()).containsExactly(BOUNDARY_TEST);
        ConditionCoverage onlyInvented = analysis.requirements().get(0).conditions().get(1);
        assertThat(onlyInvented.covered()).isFalse();
        assertThat(onlyInvented.note()).contains("kanıt olmadığı için kapsanmamış sayıldı");
        assertThat(onlyInvented.priority()).isEqualTo("MEDIUM");
        ConditionCoverage noReference = analysis.requirements().get(1).conditions().getFirst();
        assertThat(noReference.covered()).isFalse();
        assertThat(noReference.note()).isNotNull();
        assertThat(analysis.requirements().get(0).coverage()).isEqualTo(Coverage.PARTIAL);
    }

    @Test
    @DisplayName("Adında gereksinim kimliği geçen testler kodla bulunur; hiçbir koşul kapsanmamışsa çelişki not edilir")
    void taggedTestsAreFoundIndependentlyOfTheModel() {
        ScriptedLlmClient llm = new ScriptedLlmClient(reply(
                uncovered("K3.2-1", "UNIT", "LOW"), uncovered("K3.2-2", "UNIT", "LOW"),
                uncovered("A1-1", "E2E", "LOW")));

        GapAnalysis analysis = new GapAnalyzer(llm).analyze(REQUIREMENTS, CONDITIONS, inventory);

        RequirementCoverage price = analysis.requirements().get(0);
        assertThat(price.taggedTests()).containsExactly(API_TEST);
        assertThat(price.notes()).singleElement().asString().contains("adında bu kimliği taşıyan 1 test var");
        RequirementCoverage admin = analysis.requirements().get(1);
        assertThat(admin.taggedTests()).isEmpty();
        assertThat(admin.notes()).isEmpty();
    }

    @Test
    @DisplayName("Geçersiz katman ve öncelik değerleri kullanılmaz; bilinmeyen ya da yinelenen koşul kayıtları atlanır")
    void invalidValuesAndUnknownConditionsAreIgnored() {
        ScriptedLlmClient llm = new ScriptedLlmClient(reply(
                uncovered("K3.2-1", "MANUEL", "ACIL"),
                covered("K3.2-1", BOUNDARY_TEST),
                covered("K3.2-2", BOUNDARY_TEST, BOUNDARY_TEST, API_TEST),
                covered("Z9-1", BOUNDARY_TEST),
                uncovered("A1-1", "E2E", "LOW")));

        GapAnalysis analysis = new GapAnalyzer(llm).analyze(REQUIREMENTS, CONDITIONS, inventory);

        ConditionCoverage first = analysis.requirements().get(0).conditions().get(0);
        assertThat(first.covered()).isFalse();
        assertThat(first.level()).isNull();
        assertThat(first.priority()).isEqualTo("MEDIUM");
        assertThat(analysis.requirements().get(0).conditions().get(1).coveredBy())
                .containsExactly(BOUNDARY_TEST, API_TEST);
        assertThat(analysis.conditionCount()).isEqualTo(3);
        assertThat(analysis.complete()).isTrue();
    }

    @Test
    @DisplayName("Atlanan koşullar yeniden istenir; model yine atlarsa analiz eksik sayılır")
    void skippedConditionsAreRequestedAgain() {
        ScriptedLlmClient completed = new ScriptedLlmClient(
                reply(covered("K3.2-1", BOUNDARY_TEST)),
                "JSON olmayan yanıt",
                reply(covered("K3.2-2", BOUNDARY_TEST), uncovered("A1-1", "E2E", "LOW")));
        ScriptedLlmClient stillMissing = new ScriptedLlmClient(
                reply(covered("K3.2-1", BOUNDARY_TEST)), reply(), reply(covered("A1-1", API_TEST)));

        GapAnalysis complete = new GapAnalyzer(completed).analyze(REQUIREMENTS, CONDITIONS, inventory);
        GapAnalysis incomplete = new GapAnalyzer(stillMissing).analyze(REQUIREMENTS, CONDITIONS, inventory);

        assertThat(complete.complete()).isTrue();
        assertThat(complete.repairRounds()).isEqualTo(2);
        LlmRequest repair = completed.requests().get(1);
        assertThat(repair.label()).isEqualTo("eksik-test-analizi-tamamlama-1");
        assertThat(repair.prompt()).contains("- K3.2-2: ").contains("- A1-1: ").doesNotContain("- K3.2-1: ");

        assertThat(incomplete.complete()).isFalse();
        assertThat(incomplete.unanalyzedConditions()).containsExactly("K3.2-2");
        assertThat(incomplete.requirements()).extracting(RequirementCoverage::requirementId)
                .containsExactly("K3.2", "A1");
        assertThat(incomplete.requirements().getFirst().conditions()).hasSize(1);
    }

    private static String reply(String... entries) {
        return "{\"conditions\": [" + String.join(",", entries) + "]}";
    }

    private static String covered(String conditionId, String... references) {
        String list = references.length == 0 ? "" : "\"" + String.join("\", \"", references) + "\"";
        return ("{\"conditionId\": \"%s\", \"covered\": true, \"coveredBy\": [%s], "
                + "\"reason\": \"Veri satırında sınanıyor.\", \"level\": null, \"priority\": null}")
                .formatted(conditionId, list);
    }

    private static String uncovered(String conditionId, String level, String priority) {
        return ("{\"conditionId\": \"%s\", \"covered\": false, \"coveredBy\": [], "
                + "\"reason\": \" Bu koşulu sınayan test yok. \", \"level\": \"%s\", \"priority\": \"%s\"}")
                .formatted(conditionId, level, priority);
    }
}
