package com.ilanguard.aiagent.gaps;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import com.ilanguard.aiagent.gaps.GapAnalysis.Coverage;
import com.ilanguard.aiagent.gaps.GapAnalysis.MissingTest;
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
            | K3.3 | Fiyat, referansın %135'inden yüksekse şüphelidir. | `PRICE_SUSPICIOUSLY_HIGH` | UYARI |
            ## 5. Admin kararı
            | Kimlik | Kural |
            |---|---|
            | A1 | Admin şüpheli ilanı onaylayabilir. |
            """);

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
    @DisplayName("Geçerli yanıt: kapsam, kapsayan testler ve eksik test durumları doküman sırasıyla alınır")
    void acceptsValidAnalysis() {
        ScriptedLlmClient llm = new ScriptedLlmClient(reply(
                entry("A1", "NONE", "[]", missing("Admin onayı API'den sınanmalı", "INTEGRATION", "HIGH")),
                entry("K3.2", "FULL", "[\"FiyatTest#classifiesLowerBoundary\", \"IlanApiIT#suspiciousPriceIsFlagged\"]", ""),
                entry("K3.3", "PARTIAL", "[\"IlanApiIT#suspiciousPriceIsFlagged\"]",
                        missing("Üst sınır 1.350.000,01 TL birim testinde yok", "UNIT", "MEDIUM"))));

        GapAnalysis analysis = new GapAnalyzer(llm).analyze(REQUIREMENTS, inventory);

        assertThat(analysis.complete()).isTrue();
        assertThat(analysis.repairRounds()).isZero();
        assertThat(analysis.inventedReferences()).isEmpty();
        assertThat(analysis.requirements()).extracting(RequirementCoverage::requirementId)
                .containsExactly("K3.2", "K3.3", "A1");
        assertThat(analysis.requirements()).extracting(RequirementCoverage::coverage)
                .containsExactly(Coverage.FULL, Coverage.PARTIAL, Coverage.NONE);
        assertThat(analysis.requirements().get(1).missing()).containsExactly(new MissingTest(
                "Üst sınır 1.350.000,01 TL birim testinde yok", "UNIT", "MEDIUM", "Mevcut testte bu değer yok."));
        assertThat(analysis.count(Coverage.FULL)).isEqualTo(1);
        assertThat(analysis.missingTestCount()).isEqualTo(2);
    }

    @Test
    @DisplayName("İstek, gereksinim dokümanını, geçerli test atıflarını ve testlerin kaynak kodunu modele verir")
    void promptCarriesRequirementsReferencesAndSources() {
        ScriptedLlmClient llm = new ScriptedLlmClient(reply(), reply());

        new GapAnalyzer(llm).analyze(REQUIREMENTS, inventory);

        LlmRequest request = llm.requests().getFirst();
        assertThat(request.label()).isEqualTo("eksik-test-analizi");
        assertThat(request.prompt())
                .contains("Değerlendirilecek gereksinim kimlikleri: K3.2, K3.3, A1")
                .contains("- FiyatTest#classifiesLowerBoundary  [UNIT] Alt sınır doğru sınıflandırılır")
                .contains("=== IlanApiIT [INTEGRATION] com/ornek/IlanApiIT.java ===")
                .contains("@CsvSource({\"650000, NORMAL\", \"649999.99, SUSPICIOUSLY_LOW\"})")
                .contains("| A1 | Admin şüpheli ilanı onaylayabilir. |");
    }

    @Test
    @DisplayName("Depoda bulunmayan teste yapılan atıf ayıklanır ve uydurma atıf olarak raporlanır")
    void inventedTestReferencesAreRemovedAndReported() {
        ScriptedLlmClient llm = new ScriptedLlmClient(reply(
                entry("K3.2", "FULL", "[\"FiyatTest#classifiesLowerBoundary\", \"FiyatTest#olmayanTest\"]", ""),
                entry("K3.3", "FULL", "[\"HayalEdilenTest#herSeyiSinar\"]", ""),
                entry("A1", "NONE", "[]", "")));

        GapAnalysis analysis = new GapAnalyzer(llm).analyze(REQUIREMENTS, inventory);

        assertThat(analysis.inventedReferences())
                .containsExactly("K3.2: FiyatTest#olmayanTest", "K3.3: HayalEdilenTest#herSeyiSinar");
        assertThat(analysis.requirements().get(0).coveredBy()).containsExactly("FiyatTest#classifiesLowerBoundary");
        assertThat(analysis.requirements().get(1).coveredBy()).isEmpty();
        assertThat(analysis.requirements().get(1).notes())
                .containsExactly("Model kapsam bildirdi ama depoda bulunan hiçbir testi göstermedi.");
    }

    @Test
    @DisplayName("Kendi içinde çelişen değerlendirme düzeltilir ve not edilir")
    void contradictoryAssessmentsAreCorrected() {
        ScriptedLlmClient llm = new ScriptedLlmClient(reply(
                entry("K3.2", "FULL", "[\"FiyatTest#classifiesLowerBoundary\"]",
                        missing("Negatif fiyat", "UNIT", "LOW")),
                entry("K3.3", "NONE", "[\"IlanApiIT#suspiciousPriceIsFlagged\"]", ""),
                entry("A1", "BILINMEYEN", "[]", "")));

        GapAnalysis analysis = new GapAnalyzer(llm).analyze(REQUIREMENTS, inventory);

        RequirementCoverage fullWithMissing = analysis.requirements().get(0);
        assertThat(fullWithMissing.coverage()).isEqualTo(Coverage.PARTIAL);
        assertThat(fullWithMissing.notes()).singleElement().asString().contains("eksik test de listeledi");
        RequirementCoverage noneWithTests = analysis.requirements().get(1);
        assertThat(noneWithTests.coverage()).isEqualTo(Coverage.PARTIAL);
        assertThat(noneWithTests.notes()).singleElement().asString().contains("kapsayan test de gösterdi");
        assertThat(analysis.requirements().get(2).coverage()).isEqualTo(Coverage.NONE);
    }

    @Test
    @DisplayName("Adında gereksinim kimliği geçen testler kodla bulunur; model 'hiç sınanmıyor' derse çelişki not edilir")
    void taggedTestsAreFoundIndependentlyOfTheModel() {
        ScriptedLlmClient llm = new ScriptedLlmClient(reply(
                entry("K3.2", "NONE", "[]", ""), entry("K3.3", "NONE", "[]", ""), entry("A1", "NONE", "[]", "")));

        GapAnalysis analysis = new GapAnalyzer(llm).analyze(REQUIREMENTS, inventory);

        RequirementCoverage lowPrice = analysis.requirements().get(0);
        assertThat(lowPrice.taggedTests()).containsExactly("IlanApiIT#suspiciousPriceIsFlagged");
        assertThat(lowPrice.notes()).singleElement().asString()
                .contains("adında bu kimliği taşıyan 1 test var");
        RequirementCoverage admin = analysis.requirements().get(2);
        assertThat(admin.taggedTests()).isEmpty();
        assertThat(admin.notes()).isEmpty();
    }

    @Test
    @DisplayName("Geçersiz eksik test kayıtları atılır; gereksinim başına eksik sayısı sınırlıdır")
    void invalidMissingEntriesAreDroppedAndCountIsCapped() {
        String many = String.join(",",
                "{\"title\": \"\", \"level\": \"UNIT\", \"priority\": \"LOW\", \"reason\": \"başlıksız\"}",
                "{\"title\": \"Katmanı yanlış\", \"level\": \"MANUEL\", \"priority\": \"LOW\", \"reason\": \"x\"}",
                missing("Bir", "UNIT", "LOW"), missing("İki", "UNIT", "LOW"), missing("Üç", "E2E", "HIGH"),
                missing("Dört", "UNIT", "LOW"));
        ScriptedLlmClient llm = new ScriptedLlmClient(reply(
                entry("K3.2", "PARTIAL", "[\"FiyatTest#classifiesLowerBoundary\"]", many),
                entry("K3.3", "NONE", "[]", ""), entry("A1", "NONE", "[]", "")));

        GapAnalysis analysis = new GapAnalyzer(llm).analyze(REQUIREMENTS, inventory);

        assertThat(analysis.requirements().get(0).missing()).extracting(MissingTest::title)
                .containsExactly("Bir", "İki", "Üç");
    }

    @Test
    @DisplayName("Değerlendirilmeyen gereksinimler yeniden istenir; model yine atlarsa analiz eksik sayılır")
    void skippedRequirementsAreRequestedAgain() {
        ScriptedLlmClient completed = new ScriptedLlmClient(
                reply(entry("K3.2", "FULL", "[\"FiyatTest#classifiesLowerBoundary\"]", "")),
                reply(entry("K3.3", "NONE", "[]", ""), entry("A1", "NONE", "[]", "")));
        ScriptedLlmClient stillMissing = new ScriptedLlmClient(
                "JSON olmayan yanıt", reply(entry("K3.2", "NONE", "[]", ""), entry("Z9", "FULL", "[]", "")));

        GapAnalysis complete = new GapAnalyzer(completed).analyze(REQUIREMENTS, inventory);
        GapAnalysis incomplete = new GapAnalyzer(stillMissing).analyze(REQUIREMENTS, inventory);

        assertThat(complete.complete()).isTrue();
        assertThat(complete.repairRounds()).isEqualTo(1);
        assertThat(completed.requests().get(1).label()).isEqualTo("eksik-test-analizi-tamamlama-1");
        assertThat(completed.requests().get(1).prompt()).contains("Değerlendirilecek gereksinim kimlikleri: K3.3, A1");

        assertThat(incomplete.complete()).isFalse();
        assertThat(incomplete.unanalyzedRequirements()).containsExactly("K3.3", "A1");
        assertThat(incomplete.requirements()).extracting(RequirementCoverage::requirementId).containsExactly("K3.2");
    }

    private static String reply(String... entries) {
        return "{\"requirements\": [" + String.join(",", entries) + "]}";
    }

    private static String entry(String requirementId, String coverage, String coveredBy, String missing) {
        return "{\"requirementId\": \"%s\", \"coverage\": \"%s\", \"coveredBy\": %s, \"missing\": [%s]}"
                .formatted(requirementId, coverage, coveredBy, missing);
    }

    private static String missing(String title, String level, String priority) {
        return "{\"title\": \"%s\", \"level\": \"%s\", \"priority\": \"%s\", \"reason\": \"Mevcut testte bu değer yok.\"}"
                .formatted(title, level, priority);
    }
}
