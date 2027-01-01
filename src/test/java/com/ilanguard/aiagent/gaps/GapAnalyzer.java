package com.ilanguard.aiagent.gaps;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.ilanguard.aiagent.gaps.GapAnalysis.ConditionCoverage;
import com.ilanguard.aiagent.gaps.GapAnalysis.RequirementCoverage;
import com.ilanguard.aiagent.inventory.TestCaseInfo;
import com.ilanguard.aiagent.inventory.TestInventory;
import com.ilanguard.aiagent.llm.LlmClient;
import com.ilanguard.aiagent.llm.LlmRequest;
import com.ilanguard.aiagent.requirements.Requirement;
import com.ilanguard.aiagent.requirements.RequirementsDocument;
import com.ilanguard.aiagent.support.Json;

import tools.jackson.databind.JsonNode;

/**
 * Mevcut testleri gereksinimlerin test koşullarıyla karşılaştırıp eksik kalan test durumlarını belirler.
 *
 * <p>Girdi, gereksinim analizinde çıkarılan test koşullarıdır (ör. "fiyat tam sınırdaysa uyarı üretilmez").
 * Dil modeline bu koşullar ve testlerin kaynak kodu verilir; model her koşul için onu sınayan testi gösterir
 * ya da sınanmadığını gerekçesiyle bildirir. Modelin yanıtı kodla denetlenir:
 * <ul>
 *   <li><b>Kanıt zorunludur.</b> Model bir koşulun sınandığını söylüyorsa depoda gerçekten bulunan bir testi
 *       göstermelidir. Gösterdiği testler depoda yoksa atıflar ayıklanır ve koşul kapsanmamış sayılır.</li>
 *   <li><b>Kapsamı model değil kod hesaplar:</b> koşulların tümü kapsanıyorsa tam, bir kısmı kapsanıyorsa kısmi.</li>
 *   <li>Her koşul değerlendirilmiş olmalıdır; atlananlar modele yeniden sorulur.</li>
 *   <li>Adında gereksinim kimliği geçen testler modelden bağımsız sayılır; hiçbir koşulu kapsanmamış görünen
 *       bir gereksinimin böyle testleri varsa çelişki raporda görünür.</li>
 * </ul>
 */
public final class GapAnalyzer {

    public static final int MAX_REPAIR_ROUNDS = 2;
    static final int MAX_REFERENCES_PER_CONDITION = 3;

    private static final List<String> LEVELS = List.of("UNIT", "INTEGRATION", "E2E");
    private static final List<String> PRIORITIES = List.of("HIGH", "MEDIUM", "LOW");

    private static final String SYSTEM_INSTRUCTION = """
            Sen deneyimli bir test mimarısın. Bir projenin test koşullarını mevcut otomatik testlerin kaynak \
            koduyla karşılaştırır ve hangi koşulların sınanmadığını belirlersin.

            Uyman gereken ilkeler:
            - Yalnızca sana verilen test kodunda gerçekten gördüğüne dayan. Bir testin var olduğunu ya da \
            olmadığını tahmin etme; kodu oku.
            - Parametreli testlerin veri satırlarını (CsvSource, ValueSource, MethodSource) tek tek incele. \
            Bir değer orada geçiyorsa o durum sınanıyordur.
            - Bir koşulu kapsanmış saymak için onu sınayan testi göstermek zorundasın. Gösteremiyorsan koşul \
            kapsanmamıştır.
            - Yanıtın yalnızca istenen JSON olsun.
            """;

    private static final String RESPONSE_SCHEMA = """
            {
              "type": "OBJECT",
              "properties": {
                "conditions": {
                  "type": "ARRAY",
                  "items": {
                    "type": "OBJECT",
                    "properties": {
                      "conditionId": {"type": "STRING"},
                      "covered": {"type": "BOOLEAN"},
                      "coveredBy": {"type": "ARRAY", "items": {"type": "STRING"}},
                      "reason": {"type": "STRING"},
                      "level": {"type": "STRING", "nullable": true},
                      "priority": {"type": "STRING", "nullable": true}
                    },
                    "required": ["conditionId", "covered", "coveredBy", "reason"]
                  }
                }
              },
              "required": ["conditions"]
            }
            """;

    private record Condition(String id, String requirementId, String text) {
    }

    private final LlmClient llm;

    public GapAnalyzer(LlmClient llm) {
        this.llm = llm;
    }

    /**
     * @param conditions gereksinim kimliği → test koşulları (gereksinim analizinin çıktısı). Koşulu olmayan
     *                   gereksinimin kendi metni tek koşul olarak kullanılır.
     */
    public GapAnalysis analyze(RequirementsDocument requirements, Map<String, List<String>> conditions,
                               TestInventory inventory) {
        List<Condition> all = numbered(requirements, conditions);
        Set<String> knownTests = inventory.refs();
        Map<String, ConditionCoverage> analyzed = new LinkedHashMap<>();
        List<String> inventedReferences = new ArrayList<>();

        int repairRounds = 0;
        List<Condition> pending = all;
        String label = "eksik-test-analizi";
        while (true) {
            String reply = llm.generate(new LlmRequest(label, SYSTEM_INSTRUCTION,
                    taskPrompt(requirements, inventory, pending), RESPONSE_SCHEMA)).text();
            // JSON olmayan yanıtta hiçbir koşul değerlendirilmemiş sayılır ve hepsi yeniden istenir.
            for (JsonNode entry : parseOrEmpty(reply).path("conditions")) {
                String conditionId = Json.string(entry, "conditionId");
                Condition condition = pending.stream()
                        .filter(candidate -> candidate.id().equals(conditionId)).findFirst().orElse(null);
                if (condition != null && !analyzed.containsKey(condition.id())) {
                    analyzed.put(condition.id(), checked(condition, entry, knownTests, inventedReferences));
                }
            }
            pending = all.stream().filter(condition -> !analyzed.containsKey(condition.id())).toList();
            if (pending.isEmpty() || repairRounds == MAX_REPAIR_ROUNDS) {
                break;
            }
            repairRounds++;
            label = "eksik-test-analizi-tamamlama-" + repairRounds;
        }

        List<RequirementCoverage> result = new ArrayList<>();
        for (Requirement requirement : requirements.requirements()) {
            List<ConditionCoverage> ofRequirement = all.stream()
                    .filter(condition -> condition.requirementId().equals(requirement.id()))
                    .filter(condition -> analyzed.containsKey(condition.id()))
                    .map(condition -> analyzed.get(condition.id())).toList();
            if (ofRequirement.isEmpty()) {
                continue;
            }
            List<String> taggedTests = inventory.tests().stream()
                    .filter(test -> requirements.requirementsTaggedIn(test.displayName()).contains(requirement.id()))
                    .map(TestCaseInfo::ref).toList();
            List<String> notes = new ArrayList<>();
            boolean noneCovered = ofRequirement.stream().noneMatch(ConditionCoverage::covered);
            if (noneCovered && !taggedTests.isEmpty()) {
                notes.add("Hiçbir koşul kapsanmış görünmüyor, ancak adında bu kimliği taşıyan " + taggedTests.size()
                        + " test var; modelin değerlendirmesi şüpheli.");
            }
            result.add(new RequirementCoverage(requirement.id(), ofRequirement, taggedTests, List.copyOf(notes)));
        }
        return new GapAnalysis(List.copyOf(result), List.copyOf(inventedReferences),
                pending.stream().map(Condition::id).toList(), repairRounds);
    }

    private static List<Condition> numbered(RequirementsDocument requirements, Map<String, List<String>> conditions) {
        List<Condition> all = new ArrayList<>();
        for (Requirement requirement : requirements.requirements()) {
            List<String> texts = conditions.getOrDefault(requirement.id(), List.of());
            if (texts.isEmpty()) {
                texts = List.of(requirement.text());
            }
            for (int i = 0; i < texts.size(); i++) {
                all.add(new Condition(requirement.id() + "-" + (i + 1), requirement.id(),
                        texts.get(i).replaceAll("\\s+", " ").strip()));
            }
        }
        return all;
    }

    private static ConditionCoverage checked(Condition condition, JsonNode entry, Set<String> knownTests,
                                             List<String> inventedReferences) {
        String explanation = Json.string(entry, "reason");
        explanation = explanation == null ? "" : explanation.strip();

        List<String> coveredBy = new ArrayList<>();
        boolean claimedCovered = Json.bool(entry, "covered");
        if (claimedCovered) {
            for (String reference : Json.strings(entry, "coveredBy")) {
                String normalized = reference.strip();
                if (!knownTests.contains(normalized)) {
                    inventedReferences.add(condition.id() + ": " + normalized);
                } else if (!coveredBy.contains(normalized) && coveredBy.size() < MAX_REFERENCES_PER_CONDITION) {
                    coveredBy.add(normalized);
                }
            }
        }
        if (!coveredBy.isEmpty()) {
            return new ConditionCoverage(condition.id(), condition.text(), true, List.copyOf(coveredBy), null, null,
                    explanation, null);
        }

        String level = Json.string(entry, "level");
        String priority = Json.string(entry, "priority");
        String note = claimedCovered
                ? "Model bu koşulun sınandığını bildirdi ama depoda bulunan bir test gösteremedi; "
                        + "kanıt olmadığı için kapsanmamış sayıldı."
                : null;
        return new ConditionCoverage(condition.id(), condition.text(), false, List.of(),
                level != null && LEVELS.contains(level) ? level : null,
                priority != null && PRIORITIES.contains(priority) ? priority : "MEDIUM",
                explanation, note);
    }

    private static JsonNode parseOrEmpty(String reply) {
        try {
            return Json.parse(reply);
        } catch (RuntimeException e) {
            return Json.MAPPER.createObjectNode();
        }
    }

    static String taskPrompt(RequirementsDocument requirements, TestInventory inventory, List<Condition> conditions) {
        StringBuilder conditionList = new StringBuilder();
        String currentRequirement = null;
        for (Condition condition : conditions) {
            if (!condition.requirementId().equals(currentRequirement)) {
                currentRequirement = condition.requirementId();
                conditionList.append("\n## ").append(currentRequirement).append('\n');
            }
            conditionList.append("- ").append(condition.id()).append(": ").append(condition.text()).append('\n');
        }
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

                Aşağıda bir uygulamanın gereksinim dokümanı, bu gereksinimlerden çıkarılmış numaralı test \
                koşulları ve mevcut otomatik testlerin kaynak kodu var. "Test koşulları" bölümündeki HER koşul \
                için mevcut testlerin o koşulu sınayıp sınamadığını belirle:

                - `conditionId`: koşulun kimliği, listeden aynen.
                - `covered`: koşulu doğrudan sınayan en az bir test varsa `true`, yoksa `false`.
                - `coveredBy`: `covered` true ise koşulu sınayan testler, en ilgili en çok %d tanesi. Değerleri \
                "Geçerli test atıfları" listesinden AYNEN kopyala (`SinifAdi#yontemAdi`); listede olmayan bir \
                test yazma. `covered` false ise boş dizi.
                - `reason`: `covered` true ise koşulun testte nasıl sınandığı (hangi veri satırı ya da doğrulama); \
                false ise mevcut testlerin bu koşulu neden kapsamadığı ve hangi teste baktığın. Tek cümle.
                - `level`: `covered` false ise eksik testin yazılması gereken katman (`UNIT`, `INTEGRATION`, \
                `E2E`); true ise null.
                - `priority`: `covered` false ise eksikliğin önemi (`HIGH`, `MEDIUM`, `LOW`); true ise null.

                Kurallar:

                - Herhangi bir katmandaki test koşulu kapsar; aynı koşulun her katmanda yinelenmesi gerekmez.
                - Koşulun belirttiği değer ya da durum testte gerçekten geçmelidir. Benzer ama farklı bir değeri \
                sınayan test koşulu kapsamaz (ör. koşul "tam sınır değeri" diyorsa testte tam o değer olmalı).
                - Birim testleri "içinde bulunulan yıl" olarak sabit bir yıl kullanabilir. Yıla bağlı sınırları \
                (model yılı üst sınırı, araç yaşı) testin kullandığı yıla göre değerlendir; koşuldaki somut yıl \
                testtekinden farklı diye koşulu kapsanmamış sayma.
                - Listedeki her koşul için tam bir kayıt döndür; koşul atlama, listede olmayan koşul ekleme.

                # Test koşulları
                %s
                # Geçerli test atıfları

                %s
                # Gereksinim dokümanı

                %s

                # Test kaynak kodu
                %s
                """.formatted(MAX_REFERENCES_PER_CONDITION, conditionList, references,
                requirements.markdown().strip(), sources);
    }
}
