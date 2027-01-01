package com.ilanguard.aiagent.scenario;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.ilanguard.aiagent.llm.LlmClient;
import com.ilanguard.aiagent.llm.LlmRequest;
import com.ilanguard.aiagent.requirements.RequirementsDocument;
import com.ilanguard.aiagent.support.Json;

import tools.jackson.databind.JsonNode;

/**
 * Gereksinim dokümanını dil modeline analiz ettirir ve çalıştırılabilir test senaryoları üretir.
 *
 * <p>Akış: model önce her gereksinimin test koşullarını çıkarır, sonra bunları senaryoya dönüştürür.
 * Her senaryo {@link ScenarioValidator} ile denetlenir. Denetimden geçmeyen senaryolar ya da senaryosuz
 * kalan gereksinimler varsa sorunlar modele geri bildirilir ve yalnızca onların düzeltilmesi istenir
 * (en çok {@link #MAX_REPAIR_ROUNDS} tur). Böylece modelin hatası sessizce kabul edilmez, ama tek bir
 * hatalı senaryo yüzünden bütün üretim de çöpe gitmez.
 */
public final class ScenarioGenerator {

    public static final int MAX_REPAIR_ROUNDS = 2;
    static final int MAX_SCENARIOS_PER_REQUIREMENT = 3;

    private static final String SYSTEM_INSTRUCTION = """
            Sen deneyimli bir yazılım test mühendisisin. Bir web uygulamasının fonksiyonel gereksinim dokümanını \
            analiz eder, REST API ve web sayfaları üzerinden otomatik çalıştırılacak test senaryoları üretirsin.

            Uyman gereken ilkeler:
            - Beklenen sonuçları yalnızca gereksinim dokümanından ve verilen örnek verilerden türet. Dokümanda \
            yazmayan bir davranışı varsayma; emin olmadığın beklentiyi yazma.
            - Sayısal sınırları kendin hesapla ve hesabını yeniden kontrol et (ör. referans fiyatın %65'i).
            - Bir kuralı sınarken ilanın diğer alanlarını geçerli tut ki sonuç yalnızca sınanan kurala bağlı olsun.
            - Yanıtın yalnızca istenen JSON olsun.
            """;

    private static final String RESPONSE_SCHEMA = """
            {
              "type": "OBJECT",
              "properties": {
                "analysis": {
                  "type": "ARRAY",
                  "items": {
                    "type": "OBJECT",
                    "properties": {
                      "requirementId": {"type": "STRING"},
                      "conditions": {"type": "ARRAY", "items": {"type": "STRING"}}
                    },
                    "required": ["requirementId", "conditions"]
                  }
                },
                "scenarios": {
                  "type": "ARRAY",
                  "items": {
                    "type": "OBJECT",
                    "properties": {
                      "requirementId": {"type": "STRING"},
                      "title": {"type": "STRING"},
                      "technique": {
                        "type": "STRING",
                        "enum": ["BOUNDARY", "EQUIVALENCE", "NEGATIVE", "STATE", "ROBUSTNESS", "SECURITY"]
                      },
                      "steps": {
                        "type": "ARRAY",
                        "items": {
                          "type": "OBJECT",
                          "properties": {
                            "description": {"type": "STRING"},
                            "method": {"type": "STRING", "enum": ["GET", "POST"]},
                            "path": {"type": "STRING"},
                            "body": {"type": "STRING", "nullable": true},
                            "saveId": {"type": "BOOLEAN"},
                            "expectedStatus": {"type": "INTEGER", "nullable": true},
                            "expectedListingStatus": {"type": "STRING", "nullable": true},
                            "mustHaveFindings": {"type": "ARRAY", "items": {"type": "STRING"}},
                            "mustNotHaveFindings": {"type": "ARRAY", "items": {"type": "STRING"}},
                            "expectedError": {"type": "STRING", "nullable": true},
                            "bodyContains": {"type": "ARRAY", "items": {"type": "STRING"}},
                            "bodyNotContains": {"type": "ARRAY", "items": {"type": "STRING"}}
                          },
                          "required": ["description", "method", "path", "saveId"]
                        }
                      }
                    },
                    "required": ["requirementId", "title", "technique", "steps"]
                  }
                }
              },
              "required": ["analysis", "scenarios"]
            }
            """;

    private final LlmClient llm;

    public ScenarioGenerator(LlmClient llm) {
        this.llm = llm;
    }

    /**
     * @param sampleData  uygulamayla gelen örnek veriler (yetki belgeleri, referans fiyatlar)
     * @param currentYear uygulamanın saatine göre içinde bulunulan yıl; araç yaşı kuralları buna bağlıdır
     */
    public ScenarioGeneration generate(RequirementsDocument requirements, String sampleData, int currentYear) {
        ScenarioValidator validator = new ScenarioValidator(requirements);
        String task = taskPrompt(requirements, sampleData, currentYear);

        Map<String, List<String>> conditions = new LinkedHashMap<>();
        Map<String, List<JsonNode>> accepted = new LinkedHashMap<>();
        requirements.ids().forEach(id -> accepted.put(id, new ArrayList<>()));
        Set<String> seen = new HashSet<>();
        List<ScenarioGeneration.Rejected> rejected = List.of();
        List<String> rejectedJson = List.of();
        String unreadable = null;

        int repairRounds = 0;
        String prompt = task;
        String label = "senaryo-uretimi";
        while (true) {
            String reply = llm.generate(new LlmRequest(label, SYSTEM_INSTRUCTION, prompt, RESPONSE_SCHEMA)).text();

            List<ScenarioGeneration.Rejected> newlyRejected = new ArrayList<>();
            List<String> newlyRejectedJson = new ArrayList<>();
            JsonNode root = null;
            try {
                root = Json.parse(reply);
                unreadable = null;
            } catch (RuntimeException e) {
                unreadable = "Yanıt geçerli JSON değildi.";
            }
            if (root != null) {
                for (JsonNode entry : root.path("analysis")) {
                    String requirementId = Json.string(entry, "requirementId");
                    List<String> found = Json.strings(entry, "conditions");
                    if (requirementId != null && requirements.has(requirementId) && !found.isEmpty()) {
                        conditions.putIfAbsent(requirementId, found);
                    }
                }
                for (JsonNode scenario : root.path("scenarios")) {
                    List<String> problems = validator.problems(scenario);
                    if (!problems.isEmpty()) {
                        newlyRejected.add(new ScenarioGeneration.Rejected(
                                Json.string(scenario, "requirementId"), Json.string(scenario, "title"), problems));
                        newlyRejectedJson.add(scenario.toString());
                    } else if (seen.add(scenario.path("steps").toString())) {
                        List<JsonNode> forRequirement = accepted.get(Json.string(scenario, "requirementId"));
                        if (forRequirement.size() < MAX_SCENARIOS_PER_REQUIREMENT) {
                            forRequirement.add(scenario);
                        }
                    }
                }
            }
            rejected = newlyRejected;
            rejectedJson = newlyRejectedJson;

            List<String> uncovered = uncovered(accepted);
            boolean needsRepair = unreadable != null || !rejected.isEmpty() || !uncovered.isEmpty();
            if (!needsRepair || repairRounds == MAX_REPAIR_ROUNDS) {
                break;
            }
            repairRounds++;
            label = "senaryo-duzeltme-" + repairRounds;
            prompt = task + repairSection(unreadable, rejected, rejectedJson, uncovered);
        }

        return new ScenarioGeneration(conditions, numbered(validator, accepted), rejected, uncovered(accepted),
                repairRounds);
    }

    private static List<String> uncovered(Map<String, List<JsonNode>> accepted) {
        return accepted.entrySet().stream()
                .filter(entry -> entry.getValue().isEmpty()).map(Map.Entry::getKey).toList();
    }

    private static List<Scenario> numbered(ScenarioValidator validator, Map<String, List<JsonNode>> accepted) {
        List<Scenario> scenarios = new ArrayList<>();
        accepted.forEach((requirementId, nodes) -> {
            for (int i = 0; i < nodes.size(); i++) {
                scenarios.add(validator.toScenario("S-%s-%02d".formatted(requirementId, i + 1), nodes.get(i)));
            }
        });
        return List.copyOf(scenarios);
    }

    static String taskPrompt(RequirementsDocument requirements, String sampleData, int currentYear) {
        return """
                # Görev

                Aşağıdaki gereksinim dokümanındaki HER gereksinim kimliği için iki şey üret:

                1. `analysis`: gereksinimin test koşulları — eşdeğerlik sınıfları, sınır değerleri ve başka \
                kurallarla bağımlılıklar. Koşul başına bir kısa cümle, gereksinim başına 2–5 koşul.
                2. `scenarios`: bu koşullardan en önemlilerini sınayan çalıştırılabilir senaryolar. Gereksinim \
                başına 2 senaryo hedefle (en az 1, en çok %d). Sınır değeri olan kurallarda sınırın iki yanını da \
                sına: biri kuralı ihlal eden değer, diğeri tam sınırda kalıp geçerli sayılan değer. Sınırı \
                olmayan kurallarda bir geçerli, bir hatalı durum seç.

                Kapsanacak gereksinim kimlikleri: %s

                # Bağlam

                İçinde bulunulan yıl: %d. Araç yaşı ve model yılı üst sınırı bu yıla göre hesaplanır.

                # Senaryo biçimi

                Her senaryo bağımsızdır: ihtiyaç duyduğu ilanı kendi adımlarında oluşturur, başka bir senaryonun \
                verisine güvenmez. Veritabanında başka ilanlar da bulunabilir; liste yanıtlarının tamamı hakkında \
                varsayım yapma.

                Bir adım tek bir HTTP isteğidir:

                - `method`: `GET` ya da `POST`.
                - `path`: yalnızca şu adresler kullanılabilir: `/api/listings`, `/api/listings?status=...`, \
                `/api/listings/{id}`, `/api/listings/{id}/approve`, `/api/listings/{id}/reject`, \
                `/api/reference-prices`, `/listings`, `/listings/new`, `/listings/{id}`, `/admin`. \
                `/api` ile başlamayan adresler HTML sayfası döner.
                - `body`: yalnızca `POST /api/listings` için, gönderilecek gövdenin metni. Eksik alan, yanlış tür \
                ya da bozuk JSON sınamak için gövdeyi göndermek istediğin hâliyle yaz. Diğer isteklerde `null`. \
                Belirli uzunlukta metin gerekiyorsa karakterleri elle yazma, sayma hatası yaparsın: gövdede \
                `{repeat:A:120}` yazarsan gönderilmeden önce 120 tane `A` ile değiştirilir. Uzunluk sınırlarını \
                (G2) ve çok uzun girdileri bu kalıpla sına.
                - `saveId`: `POST /api/listings` adımında `true` ise yanıttaki ilan kimliği saklanır ve sonraki \
                adımların `path` alanındaki `{id}` yerine konur. Başka yer tutucu yoktur. Var olmayan bir ilan \
                için `999999999` gibi sabit bir kimlik yaz.
                - `expectedStatus`: beklenen HTTP durum kodu. Doküman kesin kodu belirlemiyorsa `null` bırak. \
                5xx yanıtı her adımda kendiliğinden hata sayılır; 5xx bekleyen senaryo yazma.
                - `expectedListingStatus`: yanıt tek bir ilansa beklenen durumu (`APPROVED`, `FLAGGED`, `REJECTED`); \
                değilse `null`.
                - `mustHaveFindings` / `mustNotHaveFindings`: yanıt tek bir ilansa, bulgularında olması / olmaması \
                gereken kodlar. Yalnızca emin olduğun kodları yaz.
                - `expectedError`: hata yanıtındaki beklenen `error` değeri; hata beklenmiyorsa `null`.
                - `bodyContains` / `bodyNotContains`: yanıt gövdesinde (JSON ya da HTML metni) aynen geçmesi / \
                geçmemesi gereken metinler. Web sayfalarını (W1, W2) sınamak için kullan. HTML sayfalarında özel \
                karakterlerin nasıl yazılacağı (ör. tırnak işaretleri) dokümanda tanımlı değildir; bir metnin \
                HTML olarak yorumlanmadığını sınamak için `bodyNotContains` ile ham etiketi ara, kaçışlı yazımın \
                tamamını `bodyContains` ile bekleme.

                Tüm kurallardan geçen ilan gövdesi (bunu temel al, yalnızca sınadığın alanı değiştir):

                ```json
                {"title": "2022 Renault Clio", "licenseCode": "3400123", "brand": "Renault", "model": "Clio", \
                "modelYear": 2022, "mileageKm": 60000, "price": 1060000}
                ```

                # Örnek veriler

                Uygulama şu kayıtlarla başlar:

                ```sql
                %s
                ```

                # Gereksinim dokümanı

                %s
                """.formatted(MAX_SCENARIOS_PER_REQUIREMENT, String.join(", ", requirements.ids()), currentYear,
                sampleData.strip(), requirements.markdown().strip());
    }

    private static String repairSection(String unreadable, List<ScenarioGeneration.Rejected> rejected,
                                        List<String> rejectedJson, List<String> uncovered) {
        StringBuilder section = new StringBuilder("""

                # Düzeltme turu

                Bu görev için verdiğin önceki yanıt otomatik denetimden tam geçmedi. Aşağıdaki sorunları gider \
                ve YALNIZCA düzeltilmiş ya da eksik kalan senaryoları döndür; kabul edilmiş senaryoları yineleme. \
                `analysis` alanını boş dizi bırakabilirsin.
                """);
        if (unreadable != null) {
            section.append('\n').append(unreadable).append(" Tüm gereksinimler için yanıtı yeniden üret.\n");
        }
        if (!rejected.isEmpty()) {
            section.append("\n## Reddedilen senaryolar\n");
            for (int i = 0; i < rejected.size(); i++) {
                section.append('\n').append(i + 1).append(". ").append(rejectedJson.get(i)).append('\n');
                rejected.get(i).problems().forEach(problem -> section.append("   - Sorun: ").append(problem).append('\n'));
            }
        }
        if (!uncovered.isEmpty()) {
            section.append("\n## Geçerli senaryosu olmayan gereksinimler\n\n")
                    .append(String.join(", ", uncovered)).append('\n');
        }
        return section.toString();
    }
}
