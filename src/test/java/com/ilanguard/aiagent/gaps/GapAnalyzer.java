package com.ilanguard.aiagent.gaps;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.ilanguard.aiagent.gaps.GapAnalysis.Coverage;
import com.ilanguard.aiagent.gaps.GapAnalysis.MissingTest;
import com.ilanguard.aiagent.gaps.GapAnalysis.RequirementCoverage;
import com.ilanguard.aiagent.inventory.TestCaseInfo;
import com.ilanguard.aiagent.inventory.TestInventory;
import com.ilanguard.aiagent.llm.LlmClient;
import com.ilanguard.aiagent.llm.LlmRequest;
import com.ilanguard.aiagent.requirements.RequirementsDocument;
import com.ilanguard.aiagent.support.Json;

import tools.jackson.databind.JsonNode;

/**
 * Mevcut testleri gereksinimlerle karşılaştırıp eksik kalan test durumlarını belirler.
 *
 * <p>Dil modeline gereksinim dokümanı ve testlerin kaynak kodu verilir; model her gereksinim için kapsamı,
 * kapsayan testleri ve eksik durumları bildirir. Modelin yanıtı kodla denetlenir:
 * <ul>
 *   <li>Her gereksinim değerlendirilmiş olmalıdır; eksik kalanlar yeniden istenir.</li>
 *   <li>Modelin atıf yaptığı her test depoda gerçekten bulunmalıdır; uydurma atıflar ayıklanır ve raporlanır.</li>
 *   <li>Kendi içinde çelişen değerlendirmeler ("kapsam tam" ama eksik test listelenmiş) düzeltilir ve not edilir.</li>
 *   <li>Adında gereksinim kimliği geçen testler modelden bağımsız sayılır; model böyle bir gereksinime
 *       "hiç sınanmıyor" derse çelişki raporda görünür.</li>
 * </ul>
 */
public final class GapAnalyzer {

    public static final int MAX_REPAIR_ROUNDS = 1;
    static final int MAX_MISSING_PER_REQUIREMENT = 3;

    private static final List<String> LEVELS = List.of("UNIT", "INTEGRATION", "E2E");
    private static final List<String> PRIORITIES = List.of("HIGH", "MEDIUM", "LOW");

    private static final String SYSTEM_INSTRUCTION = """
            Sen deneyimli bir test mimarısın. Bir projenin gereksinim dokümanını mevcut otomatik testleriyle \
            karşılaştırır ve eksik kalan test durumlarını belirlersin.

            Uyman gereken ilkeler:
            - Yalnızca sana verilen test kodunda gerçekten gördüğüne dayan. Bir testin var olduğunu ya da \
            olmadığını tahmin etme; kodu oku.
            - Parametreli testlerin veri satırlarını (CsvSource, ValueSource, MethodSource) tek tek incele. \
            Bir değer orada geçiyorsa o durum sınanıyordur.
            - Emin olmadığın bir eksiği yazma. Az ama doğru bulgu, çok ama yanlış bulgudan değerlidir.
            - Yanıtın yalnızca istenen JSON olsun.
            """;

    private static final String RESPONSE_SCHEMA = """
            {
              "type": "OBJECT",
              "properties": {
                "requirements": {
                  "type": "ARRAY",
                  "items": {
                    "type": "OBJECT",
                    "properties": {
                      "requirementId": {"type": "STRING"},
                      "coverage": {"type": "STRING", "enum": ["FULL", "PARTIAL", "NONE"]},
                      "coveredBy": {"type": "ARRAY", "items": {"type": "STRING"}},
                      "missing": {
                        "type": "ARRAY",
                        "items": {
                          "type": "OBJECT",
                          "properties": {
                            "title": {"type": "STRING"},
                            "level": {"type": "STRING", "enum": ["UNIT", "INTEGRATION", "E2E"]},
                            "priority": {"type": "STRING", "enum": ["HIGH", "MEDIUM", "LOW"]},
                            "reason": {"type": "STRING"}
                          },
                          "required": ["title", "level", "priority", "reason"]
                        }
                      }
                    },
                    "required": ["requirementId", "coverage", "coveredBy", "missing"]
                  }
                }
              },
              "required": ["requirements"]
            }
            """;

    private final LlmClient llm;

    public GapAnalyzer(LlmClient llm) {
        this.llm = llm;
    }

    public GapAnalysis analyze(RequirementsDocument requirements, TestInventory inventory) {
        Set<String> knownTests = inventory.refs();
        Map<String, RequirementCoverage> analyzed = new LinkedHashMap<>();
        List<String> inventedReferences = new ArrayList<>();

        int repairRounds = 0;
        List<String> pending = requirements.ids();
        String label = "eksik-test-analizi";
        while (true) {
            String reply = llm.generate(new LlmRequest(label, SYSTEM_INSTRUCTION,
                    taskPrompt(requirements, inventory, pending), RESPONSE_SCHEMA)).text();
            try {
                for (JsonNode entry : Json.parse(reply).path("requirements")) {
                    String requirementId = Json.string(entry, "requirementId");
                    if (requirementId != null && requirements.has(requirementId)
                            && !analyzed.containsKey(requirementId)) {
                        analyzed.put(requirementId,
                                checked(requirementId, entry, requirements, inventory, knownTests, inventedReferences));
                    }
                }
            } catch (RuntimeException e) {
                // JSON olmayan yanıt: hiçbir gereksinim değerlendirilmemiş sayılır ve yeniden istenir.
            }
            pending = requirements.ids().stream().filter(id -> !analyzed.containsKey(id)).toList();
            if (pending.isEmpty() || repairRounds == MAX_REPAIR_ROUNDS) {
                break;
            }
            repairRounds++;
            label = "eksik-test-analizi-tamamlama-" + repairRounds;
        }

        List<RequirementCoverage> inDocumentOrder = requirements.ids().stream()
                .filter(analyzed::containsKey).map(analyzed::get).toList();
        return new GapAnalysis(inDocumentOrder, List.copyOf(inventedReferences), pending, repairRounds);
    }

    private static RequirementCoverage checked(String requirementId, JsonNode entry, RequirementsDocument requirements,
                                               TestInventory inventory, Set<String> knownTests,
                                               List<String> inventedReferences) {
        List<String> notes = new ArrayList<>();

        List<String> coveredBy = new ArrayList<>();
        for (String reference : Json.strings(entry, "coveredBy")) {
            String normalized = reference.strip();
            if (knownTests.contains(normalized)) {
                if (!coveredBy.contains(normalized)) {
                    coveredBy.add(normalized);
                }
            } else {
                inventedReferences.add(requirementId + ": " + normalized);
            }
        }

        List<MissingTest> missing = new ArrayList<>();
        for (JsonNode node : entry.path("missing")) {
            String title = Json.string(node, "title");
            String level = Json.string(node, "level");
            String priority = Json.string(node, "priority");
            String reason = Json.string(node, "reason");
            boolean valid = title != null && !title.isBlank() && reason != null && !reason.isBlank()
                    && LEVELS.contains(level) && PRIORITIES.contains(priority);
            if (valid && missing.size() < MAX_MISSING_PER_REQUIREMENT) {
                missing.add(new MissingTest(title.strip(), level, priority, reason.strip()));
            }
        }

        List<String> taggedTests = inventory.tests().stream()
                .filter(test -> requirements.requirementsTaggedIn(test.displayName()).contains(requirementId))
                .map(TestCaseInfo::ref).toList();

        Coverage coverage = coverageOf(Json.string(entry, "coverage"));
        if (coverage == Coverage.FULL && !missing.isEmpty()) {
            coverage = Coverage.PARTIAL;
            notes.add("Model kapsamı \"tam\" olarak bildirdi ama eksik test de listeledi; kapsam \"kısmi\" sayıldı.");
        }
        if (coverage == Coverage.NONE && !coveredBy.isEmpty()) {
            coverage = Coverage.PARTIAL;
            notes.add("Model kapsamı \"yok\" olarak bildirdi ama kapsayan test de gösterdi; kapsam \"kısmi\" sayıldı.");
        }
        if (coverage == Coverage.NONE && !taggedTests.isEmpty()) {
            notes.add("Model bu gereksinimin hiç sınanmadığını bildirdi, ancak adında bu kimliği taşıyan "
                    + taggedTests.size() + " test var; modelin değerlendirmesi şüpheli.");
        }
        if (coverage != Coverage.NONE && coveredBy.isEmpty()) {
            notes.add("Model kapsam bildirdi ama depoda bulunan hiçbir testi göstermedi.");
        }
        return new RequirementCoverage(requirementId, coverage, List.copyOf(coveredBy), List.copyOf(missing),
                taggedTests, List.copyOf(notes));
    }

    private static Coverage coverageOf(String value) {
        try {
            return Coverage.valueOf(value);
        } catch (IllegalArgumentException | NullPointerException e) {
            return Coverage.NONE;
        }
    }

    static String taskPrompt(RequirementsDocument requirements, TestInventory inventory, List<String> requirementIds) {
        StringBuilder references = new StringBuilder();
        for (TestCaseInfo test : inventory.tests()) {
            references.append("- ").append(test.ref()).append("  [").append(test.level()).append("] ")
                    .append(test.displayName()).append('\n');
        }
        StringBuilder sources = new StringBuilder();
        for (TestInventory.TestClass testClass : inventory.classes()) {
            sources.append("\n=== ").append(testClass.name()).append(" [").append(testClass.level()).append("] ")
                    .append(testClass.path()).append(" ===\n\n").append(testClass.source().strip()).append('\n');
        }
        return """
                # Görev

                Aşağıdaki gereksinim kimliklerinin her biri için mevcut testleri incele ve şunları bildir:

                - `coverage`: `FULL` (gereksinimin önemli koşullarının tümü — geçerli durum, sınır değerleri, \
                hatalı girdiler — sınanıyor), `PARTIAL` (bir kısmı sınanıyor) ya da `NONE` (hiç sınanmıyor).
                - `coveredBy`: gereksinimi sınayan testler, en ilgili en çok 6 tanesi. Değerleri "Geçerli test \
                atıfları" listesinden AYNEN kopyala (`SinifAdi#yontemAdi`); listede olmayan bir test yazma.
                - `missing`: mevcut testlerde bulunmayan ve yazılmaya değer test durumları, en çok %d tane. \
                Her biri için `title` (somut değerlerle ne sınanacağı), `level` (`UNIT`, `INTEGRATION`, `E2E`), \
                `priority` (`HIGH`, `MEDIUM`, `LOW`) ve `reason` (hangi teste baktığını ve o testin bu durumu \
                neden kapsamadığını söyle).

                Kurallar:

                - Kapsam `FULL` ise `missing` boş olmalıdır.
                - Aynı davranış başka bir katmanda sınanıyorsa eksik sayma; yalnızca o katmana özgü bir risk varsa yaz.
                - Dokümanın "kapsam dışı" dediği konular (ör. admin ekranı için kimlik doğrulama) eksik değildir.

                Değerlendirilecek gereksinim kimlikleri: %s

                # Geçerli test atıfları

                %s
                # Gereksinim dokümanı

                %s

                # Test kaynak kodu
                %s
                """.formatted(MAX_MISSING_PER_REQUIREMENT, String.join(", ", requirementIds), references,
                requirements.markdown().strip(), sources);
    }
}
