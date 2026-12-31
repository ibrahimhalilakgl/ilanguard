package com.ilanguard.aiagent.report;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import com.ilanguard.aiagent.gaps.GapAnalysis;
import com.ilanguard.aiagent.gaps.GapAnalysis.Coverage;
import com.ilanguard.aiagent.gaps.GapAnalysis.ConditionCoverage;
import com.ilanguard.aiagent.gaps.GapAnalysis.RequirementCoverage;
import com.ilanguard.aiagent.inventory.TestInventory;
import com.ilanguard.aiagent.llm.RecordingLlmClient;
import com.ilanguard.aiagent.requirements.RequirementsDocument;
import com.ilanguard.aiagent.scenario.Scenario;
import com.ilanguard.aiagent.scenario.ScenarioGeneration;
import com.ilanguard.aiagent.scenario.ScenarioStep;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

@DisplayName("Ajan raporu")
class AgentReportTest {

    private static final RequirementsDocument REQUIREMENTS = RequirementsDocument.parse("""
            | Kimlik | Kural | Bulgu | Düzey |
            |---|---|---|---|
            | K3.2 | Fiyat, referansın %65'inden düşükse şüphelidir. | `PRICE_SUSPICIOUSLY_LOW` | UYARI |
            | W1 | Kullanıcının girdiği metinler düz metin olarak gösterilir. |
            """);

    @TempDir
    Path sourceRoot;

    private TestInventory inventory;

    @BeforeEach
    void createTestTree() throws IOException {
        Files.writeString(sourceRoot.resolve("FiyatTest.java"), """
                class FiyatTest {
                    @Test
                    void classifiesLowerBoundary() {
                    }
                }
                """);
        inventory = TestInventory.scan(sourceRoot);
    }

    @Test
    @DisplayName("Başarılı koşu: özet, senaryolar, eksik testler ve model çağrıları raporda yer alır")
    void successfulRunIsReportedInFull() {
        ScenarioGeneration scenarios = new ScenarioGeneration(
                Map.of("K3.2", List.of("fiyat < %65 → şüpheli", "fiyat = %65 → normal")),
                List.of(new Scenario("S-K3.2-01", "K3.2", "Sınırın altındaki fiyat", "BOUNDARY", List.of(
                        step("POST", "/api/listings", "{\"price\": 688999.99}", 201, "FLAGGED",
                                List.of("PRICE_SUSPICIOUSLY_LOW"), List.of()))),
                        new Scenario("S-W1-01", "W1", "Betik çalışmaz", "SECURITY", List.of(
                                step("GET", "/listings/{id}", null, null, null, List.of(),
                                        List.of("<script>alert(1)</script>"))))),
                List.of(), List.of(), 0);
        GapAnalysis gaps = new GapAnalysis(List.of(
                new RequirementCoverage("K3.2", List.of(
                        covered("K3.2-1", "fiyat < %65 → şüpheli", "FiyatTest#classifiesLowerBoundary"),
                        uncovered("K3.2-2", "fiyat = %65 → normal", "UNIT", "LOW", "Tam sınır değeri | testte yok.", null),
                        uncovered("K3.2-3", "referans yoksa kural çalışmaz", null, "HIGH", "Bu durum sınanmıyor.",
                                "Model bu koşulun sınandığını bildirdi ama depoda bulunan bir test gösteremedi.")),
                        List.of("FiyatTest#classifiesLowerBoundary"), List.of()),
                new RequirementCoverage("W1", List.of(covered("W1-1", "betik çalışmaz", "FiyatTest#classifiesLowerBoundary")),
                        List.of(), List.of())),
                List.of("K3.2-3: HayalTest#yok"), List.of(), 0);
        List<RecordingLlmClient.Call> calls = List.of(
                new RecordingLlmClient.Call("senaryo-uretimi", "gemini-3.8-flash", 4300, 7200, 1300, 50_600),
                new RecordingLlmClient.Call("eksik-test-analizi", "gemini-3.8-flash", 41_000, 3000, 2000, 30_400));

        String report = AgentReport.markdown(REQUIREMENTS, inventory, scenarios, gaps, calls, List.of());

        assertThat(report.indexOf("| Yüksek | K3.2-3")).isLessThan(report.indexOf("| Düşük | K3.2-2"));
        assertThat(report)
                .contains("**Sonuç: ✅ başarılı.**")
                .contains("| Analiz edilen gereksinim | 2 |")
                .contains("| Üretilen senaryo | 2 (denetimden geçemeyip atılan: 0, modele düzelttirme turu: 0) |")
                .contains("| İncelenen mevcut test yöntemi | 1 (1 birim, 0 entegrasyon, 0 uçtan uca) |")
                .contains("| Gereksinim kapsamı | 1 tam, 1 kısmi, 0 yok — 4 test koşulunun 2 tanesini sınayan mevcut test gösterildi |")
                .contains("| Mevcut testlerde eksik kalan test durumu | 2 |")
                .contains("| Dil modeli | gemini-3.8-flash — 2 çağrı, 81 sn |")
                .contains("| K3.2 | 2 | 1 | Sınır değer |")
                .contains("- fiyat &lt; %65 → şüpheli")
                .contains("| **S-K3.2-01** Sınırın altındaki fiyat | Sınır değer | 1. <code>POST /api/listings</code> "
                        + "<code>{\"price\": 688999.99}</code> → HTTP 201, durum FLAGGED, bulgu var: PRICE_SUSPICIOUSLY_LOW |")
                .contains("| K3.2 | 🟡 Kısmi | 1 / 3 | 1 | 1 |")
                .contains("| W1 | ✅ Tam | 1 / 1 | 1 | 0 |")
                .contains("| Yüksek | K3.2-3 | referans yoksa kural çalışmaz | – | Bu durum sınanmıyor. |")
                .contains("| Düşük | K3.2-2 | fiyat = %65 → normal | Birim | Tam sınır değeri \\| testte yok. |")
                .contains("- Depoda bulunmayan teste atıf (ayıklandı): <code>K3.2-3: HayalTest#yok</code>")
                .contains("- K3.2-3: Model bu koşulun sınandığını bildirdi ama depoda bulunan bir test gösteremedi.")
                .contains("- ✅ **K3.2-1** fiyat &lt; %65 → şüpheli — `FiyatTest#classifiesLowerBoundary`<br>Veri satırında sınanıyor.")
                .contains("- ❌ **K3.2-2** fiyat = %65 → normal<br>Tam sınır değeri | testte yok.")
                .contains("| 2 | eksik-test-analizi | gemini-3.8-flash | 30.4 sn | 41000 | 3000 | 2000 |");
    }

    @Test
    @DisplayName("Tüm koşullar kapsanıyorsa eksik test tablosu yerine bunu söyleyen bir cümle yazılır")
    void fullCoverageIsStatedExplicitly() {
        GapAnalysis gaps = new GapAnalysis(List.of(new RequirementCoverage("W1",
                List.of(covered("W1-1", "betik çalışmaz", "FiyatTest#classifiesLowerBoundary")), List.of(), List.of())),
                List.of(), List.of(), 0);

        String report = AgentReport.markdown(REQUIREMENTS, inventory, null, gaps, List.of(), List.of());

        assertThat(report)
                .contains("Test koşullarının tümü için onu sınayan bir test gösterildi; eksik test durumu bulunmadı.")
                .doesNotContain("**Mevcut testlerde eksik kalan test durumları**")
                .doesNotContain("**Kodun modelin yanıtında bulduğu sorunlar**");
    }

    @Test
    @DisplayName("Modelden gelen metin tabloyu ya da sayfayı bozamaz: HTML ve tablo ayırıcıları etkisizleştirilir")
    void modelTextCannotBreakTheReport() {
        assertThat(AgentReport.cell("Üst sınır | 1.431.000,01 TL\nikinci satır"))
                .isEqualTo("Üst sınır \\| 1.431.000,01 TL ikinci satır");
        assertThat(AgentReport.cell("<script>alert(1)</script> & <b>"))
                .isEqualTo("&lt;script&gt;alert(1)&lt;/script&gt; &amp; &lt;b&gt;");

        ScenarioGeneration scenarios = new ScenarioGeneration(Map.of(), List.of(
                new Scenario("S-W1-01", "W1", "Betik <img src=x onerror=alert(1)> çalışmaz", "SECURITY", List.of(
                        step("POST", "/api/listings", "{\"title\": \"<script>alert(1)</script>\"}", 201, null,
                                List.of(), List.of("<script>alert(1)</script>"))))),
                List.of(), List.of(), 0);

        String report = AgentReport.markdown(REQUIREMENTS, inventory, scenarios, null, List.of(), List.of());

        assertThat(report)
                .doesNotContain("<script>")
                .doesNotContain("<img")
                .contains("Betik &lt;img src=x onerror=alert(1)&gt; çalışmaz")
                .contains("gövdede yok: \"&lt;script&gt;alert(1)&lt;/script&gt;\"");
    }

    @Test
    @DisplayName("Başarısız koşu: nedenler başta gösterilir, tamamlanamayan adımlar belirtilir")
    void failedRunShowsReasonsAndIncompleteSteps() {
        List<RecordingLlmClient.Call> calls =
                List.of(new RecordingLlmClient.Call("senaryo-uretimi", null, 0, 0, 0, 12_000));

        String report = AgentReport.markdown(REQUIREMENTS, inventory, null, null, calls,
                List.of("Senaryo üretimi: Dil modelinden yanıt alınamadı\n - model-a, deneme 1: HTTP 503"));

        assertThat(report)
                .contains("**Sonuç: ❌ başarısız.**")
                .contains("- Senaryo üretimi: Dil modelinden yanıt alınamadı\n   - model-a, deneme 1: HTTP 503")
                .contains("| Üretilen senaryo | üretilemedi |")
                .contains("| Gereksinim kapsamı | değerlendirilemedi |")
                .contains("| Dil modeli | yanıt alınamadı — 1 çağrı, 12 sn |")
                .contains("### 1. Gereksinim analizi ve üretilen senaryolar\n\nBu adım tamamlanamadı.")
                .contains("### 2. Eksik test analizi\n\nBu adım tamamlanamadı.")
                .contains("| 1 | senaryo-uretimi | ❌ yanıt alınamadı | 12.0 sn | 0 | 0 | 0 |");
    }

    private static ConditionCoverage covered(String id, String text, String reference) {
        return new ConditionCoverage(id, text, true, List.of(reference), null, null, "Veri satırında sınanıyor.", null);
    }

    private static ConditionCoverage uncovered(String id, String text, String level, String priority,
                                               String explanation, String note) {
        return new ConditionCoverage(id, text, false, List.of(), level, priority, explanation, note);
    }

    private static ScenarioStep step(String method, String path, String body, Integer status, String listingStatus,
                                     List<String> mustHave, List<String> bodyNotContains) {
        return new ScenarioStep("adım", method, path, body, false, status, listingStatus, mustHave, List.of(), null,
                List.of(), bodyNotContains);
    }
}
