package com.ilanguard.aiagent.scenario;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ilanguard.aiagent.llm.LlmException;
import com.ilanguard.aiagent.llm.LlmRequest;
import com.ilanguard.aiagent.llm.ScriptedLlmClient;
import com.ilanguard.aiagent.requirements.RequirementsDocument;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Üretici, sahte bir dil modeliyle sınanır: modelin iyi, hatalı ve eksik yanıtlarına nasıl davrandığı. */
@DisplayName("Senaryo üreticisi")
class ScenarioGeneratorTest {

    /** İki kurallı küçük bir doküman; gerçek dokümanla aynı tablo biçiminde. */
    private static final RequirementsDocument REQUIREMENTS = RequirementsDocument.parse("""
            # Örnek gereksinimler
            ### K2 – Veri tutarlılığı
            | Kimlik | Kural | Bulgu | Düzey |
            |---|---|---|---|
            | K2.1 | Fiyat sıfırdan büyük olmalıdır. | `PRICE_NOT_POSITIVE` | HATA |
            ## 4. İlan durumu
            | Kimlik | Koşul | Durum |
            |---|---|---|
            | D1 | En az bir HATA var | `REJECTED` |
            | D3 | Hiç bulgu yok | `APPROVED` |
            """);

    private static final String PRICE_SCENARIO = scenario("K2.1", "Sıfır fiyat reddedilir", 201, "REJECTED");
    private static final String REJECTED_SCENARIO = scenario("D1", "Hatalı ilan reddedilir", 201, "REJECTED")
            .replace("\\\"price\\\": 0", "\\\"price\\\": -5");
    private static final String APPROVED_SCENARIO = scenario("D3", "Temiz ilan onaylanır", 201, "APPROVED")
            .replace("\\\"price\\\": 0", "\\\"price\\\": 1060000");

    @Test
    @DisplayName("Geçerli yanıt: koşullar ve senaryolar alınır, senaryolara gereksinime göre kimlik verilir")
    void acceptsValidReplyAndNumbersScenarios() {
        ScriptedLlmClient llm = new ScriptedLlmClient(reply("""
                {"requirementId": "K2.1", "conditions": ["fiyat = 0 → hata", "fiyat = 0.01 → geçerli"]}""",
                PRICE_SCENARIO, REJECTED_SCENARIO, APPROVED_SCENARIO,
                scenario("K2.1", "Negatif fiyat reddedilir", 201, "REJECTED").replace("\\\"price\\\": 0", "\\\"price\\\": -1")));

        ScenarioGeneration generation = new ScenarioGenerator(llm).generate(REQUIREMENTS, "INSERT ...", 2026);

        assertThat(generation.complete()).isTrue();
        assertThat(generation.repairRounds()).isZero();
        assertThat(generation.rejected()).isEmpty();
        assertThat(generation.scenarios()).extracting(Scenario::id)
                .containsExactly("S-K2.1-01", "S-K2.1-02", "S-D1-01", "S-D3-01");
        assertThat(generation.scenariosFor("K2.1")).extracting(Scenario::title)
                .containsExactly("Sıfır fiyat reddedilir", "Negatif fiyat reddedilir");
        assertThat(generation.conditions()).containsOnlyKeys("K2.1");
        assertThat(generation.conditions().get("K2.1")).hasSize(2);
        assertThat(llm.requests()).hasSize(1);
    }

    @Test
    @DisplayName("İstek, gereksinim dokümanını, örnek verileri, yılı ve kapsanacak kimlikleri modele verir")
    void promptCarriesDocumentSampleDataAndYear() {
        ScriptedLlmClient llm = new ScriptedLlmClient(reply("", PRICE_SCENARIO, REJECTED_SCENARIO, APPROVED_SCENARIO));

        new ScenarioGenerator(llm).generate(REQUIREMENTS, "INSERT INTO reference_price ...", 2027);

        LlmRequest request = llm.requests().getFirst();
        assertThat(request.label()).isEqualTo("senaryo-uretimi");
        assertThat(request.prompt())
                .contains("Kapsanacak gereksinim kimlikleri: K2.1, D1, D3")
                .contains("İçinde bulunulan yıl: 2027")
                .contains("INSERT INTO reference_price ...")
                .contains("| K2.1 | Fiyat sıfırdan büyük olmalıdır.");
        assertThat(request.responseSchemaJson()).contains("\"scenarios\"");
    }

    @Test
    @DisplayName("Denetimden geçmeyen senaryo, nedeniyle birlikte modele geri gönderilir ve düzeltilmişi kabul edilir")
    void invalidScenarioIsSentBackForRepair() {
        String invalid = scenario("K2.1", "Sıfır fiyat sunucu hatası verir", 500, "REJECTED");
        ScriptedLlmClient llm = new ScriptedLlmClient(
                reply("", invalid, REJECTED_SCENARIO, APPROVED_SCENARIO),
                reply("", PRICE_SCENARIO));

        ScenarioGeneration generation = new ScenarioGenerator(llm).generate(REQUIREMENTS, "", 2026);

        assertThat(generation.complete()).isTrue();
        assertThat(generation.repairRounds()).isEqualTo(1);
        assertThat(generation.rejected()).isEmpty();
        assertThat(generation.scenarios()).extracting(Scenario::id).containsExactly("S-K2.1-01", "S-D1-01", "S-D3-01");

        LlmRequest repair = llm.requests().get(1);
        assertThat(repair.label()).isEqualTo("senaryo-duzeltme-1");
        assertThat(repair.prompt())
                .contains("# Düzeltme turu")
                .contains("Sıfır fiyat sunucu hatası verir")
                .contains("Sorun: adım 1: 5xx yanıtı beklenemez (R1); expectedStatus: 500")
                .contains("## Geçerli senaryosu olmayan gereksinimler\n\nK2.1");
    }

    @Test
    @DisplayName("Senaryosuz kalan gereksinim için yeniden istenir; model yine üretmezse üretim eksik sayılır")
    void uncoveredRequirementFailsGenerationAfterRepairRounds() {
        String onlyTwo = reply("", PRICE_SCENARIO, REJECTED_SCENARIO);
        ScriptedLlmClient llm = new ScriptedLlmClient(onlyTwo, reply(""), reply(""));

        ScenarioGeneration generation = new ScenarioGenerator(llm).generate(REQUIREMENTS, "", 2026);

        assertThat(generation.complete()).isFalse();
        assertThat(generation.uncoveredRequirements()).containsExactly("D3");
        assertThat(generation.repairRounds()).isEqualTo(ScenarioGenerator.MAX_REPAIR_ROUNDS);
        assertThat(generation.scenarios()).hasSize(2);
        assertThat(llm.requests()).hasSize(3);
    }

    @Test
    @DisplayName("Düzeltme turlarından sonra da geçersiz kalan senaryo atılır ve nedeniyle raporlanır")
    void scenarioStillInvalidAfterRepairIsDroppedAndReported() {
        String unknownCode = scenario("D1", "Bilinmeyen bulgu bekleyen senaryo", 201, "REJECTED")
                .replace("\"mustHaveFindings\": []", "\"mustHaveFindings\": [\"UYDURMA\"]");
        String first = reply("", PRICE_SCENARIO, REJECTED_SCENARIO, APPROVED_SCENARIO, unknownCode);
        ScriptedLlmClient llm = new ScriptedLlmClient(first, reply("", unknownCode), reply("", unknownCode));

        ScenarioGeneration generation = new ScenarioGenerator(llm).generate(REQUIREMENTS, "", 2026);

        assertThat(generation.complete()).isTrue();
        assertThat(generation.scenarios()).hasSize(3);
        assertThat(generation.rejected()).singleElement().satisfies(rejected -> {
            assertThat(rejected.requirementId()).isEqualTo("D1");
            assertThat(rejected.title()).isEqualTo("Bilinmeyen bulgu bekleyen senaryo");
            assertThat(rejected.problems())
                    .containsExactly("adım 1: mustHaveFindings içinde bilinmeyen bulgu kodu: UYDURMA");
        });
    }

    @Test
    @DisplayName("JSON olmayan yanıt düzeltme turuyla yeniden istenir")
    void unreadableReplyIsRequestedAgain() {
        ScriptedLlmClient llm = new ScriptedLlmClient("Üzgünüm, yanıt veremiyorum.",
                reply("", PRICE_SCENARIO, REJECTED_SCENARIO, APPROVED_SCENARIO));

        ScenarioGeneration generation = new ScenarioGenerator(llm).generate(REQUIREMENTS, "", 2026);

        assertThat(generation.complete()).isTrue();
        assertThat(generation.repairRounds()).isEqualTo(1);
        assertThat(llm.requests().get(1).prompt()).contains("Yanıt geçerli JSON değildi.");
    }

    @Test
    @DisplayName("Aynı adımları yineleyen senaryo bir kez alınır; gereksinim başına senaryo sayısı sınırlıdır")
    void dropsDuplicatesAndCapsScenariosPerRequirement() {
        String second = PRICE_SCENARIO.replace("\\\"price\\\": 0", "\\\"price\\\": -1");
        String third = PRICE_SCENARIO.replace("\\\"price\\\": 0", "\\\"price\\\": -2");
        String fourth = PRICE_SCENARIO.replace("\\\"price\\\": 0", "\\\"price\\\": -3");
        ScriptedLlmClient llm = new ScriptedLlmClient(reply("", PRICE_SCENARIO, PRICE_SCENARIO, second, third, fourth,
                REJECTED_SCENARIO, APPROVED_SCENARIO));

        ScenarioGeneration generation = new ScenarioGenerator(llm).generate(REQUIREMENTS, "", 2026);

        assertThat(generation.scenariosFor("K2.1")).hasSize(ScenarioGenerator.MAX_SCENARIOS_PER_REQUIREMENT);
        assertThat(generation.scenariosFor("K2.1")).extracting(s -> s.steps().getFirst().body())
                .doesNotHaveDuplicates();
    }

    @Test
    @DisplayName("Modele ulaşılamazsa hata gizlenmez, olduğu gibi yükselir")
    void llmFailurePropagates() {
        ScriptedLlmClient llm = new ScriptedLlmClient();

        assertThatThrownBy(() -> new ScenarioGenerator(llm).generate(REQUIREMENTS, "", 2026))
                .isInstanceOf(LlmException.class);
    }

    private static String reply(String analysisEntries, String... scenarios) {
        return "{\"analysis\": [" + analysisEntries + "], \"scenarios\": [" + String.join(",", scenarios) + "]}";
    }

    private static String scenario(String requirementId, String title, int expectedStatus, String listingStatus) {
        return """
                {"requirementId": "%s", "title": "%s", "technique": "NEGATIVE",
                 "steps": [{"description": "İlan gönder", "method": "POST", "path": "/api/listings",
                            "body": "{\\"title\\": \\"Clio\\", \\"price\\": 0}", "saveId": false,
                            "expectedStatus": %d, "expectedListingStatus": "%s",
                            "mustHaveFindings": [], "mustNotHaveFindings": []}]}
                """.formatted(requirementId, title, expectedStatus, listingStatus);
    }
}
