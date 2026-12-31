package com.ilanguard.aiagent.gaps;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Eksik test analizinin sonucu: her gereksinimin her test koşulu için, o koşulu sınayan mevcut bir test var mı?
 *
 * @param requirements        gereksinim başına koşulların durumu, doküman sırasıyla
 * @param inventedReferences  modelin atıf yaptığı ama depoda bulunmayan testler; kod tarafından ayıklanır
 * @param unanalyzedConditions modelin değerlendirmediği koşullar; boş değilse analiz eksiktir
 * @param repairRounds        modele kaç kez tamamlama isteği gönderildiği
 */
public record GapAnalysis(
        List<RequirementCoverage> requirements,
        List<String> inventedReferences,
        List<String> unanalyzedConditions,
        int repairRounds) {

    /** Gereksinimin kapsam düzeyi. Model bildirmez; koşulların durumundan kodla hesaplanır. */
    public enum Coverage {
        FULL("Tam"), PARTIAL("Kısmi"), NONE("Yok");

        private final String label;

        Coverage(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }

        static Coverage of(long covered, long total) {
            if (covered == total) {
                return FULL;
            }
            return covered == 0 ? NONE : PARTIAL;
        }
    }

    /**
     * Tek bir test koşulunun durumu.
     *
     * @param id          koşulun kimliği (ör. {@code K3.2-1})
     * @param covered     koşulu sınayan, depoda gerçekten bulunan en az bir test gösterildiyse {@code true}
     * @param coveredBy   koşulu sınayan testler ({@code SinifAdi#yontemAdi}); hepsi envanterde vardır
     * @param level       kapsanmayan koşul için önerilen test katmanı (UNIT, INTEGRATION, E2E); yoksa {@code null}
     * @param priority    kapsanmayan koşul için önem (HIGH, MEDIUM, LOW); kapsanan koşulda {@code null}
     * @param explanation modelin gerekçesi: koşul nasıl sınanıyor ya da neden sınanmıyor
     * @param note        kodun modelin değerlendirmesini değiştirdiği durumda açıklaması; yoksa {@code null}
     */
    public record ConditionCoverage(String id, String text, boolean covered, List<String> coveredBy, String level,
                                    String priority, String explanation, String note) {
    }

    /**
     * @param taggedTests adında bu gereksinimin kimliği geçen testler; modelden bağımsız, kodla bulunur
     * @param notes       kodun bulduğu tutarsızlıklar
     */
    public record RequirementCoverage(String requirementId, List<ConditionCoverage> conditions,
                                      List<String> taggedTests, List<String> notes) {

        @JsonProperty
        public Coverage coverage() {
            return Coverage.of(coveredCount(), conditions.size());
        }

        public long coveredCount() {
            return conditions.stream().filter(ConditionCoverage::covered).count();
        }

        public List<ConditionCoverage> uncovered() {
            return conditions.stream().filter(condition -> !condition.covered()).toList();
        }

        public List<String> coveringTests() {
            return conditions.stream().flatMap(condition -> condition.coveredBy().stream()).distinct().toList();
        }
    }

    public boolean complete() {
        return unanalyzedConditions.isEmpty();
    }

    public long count(Coverage coverage) {
        return requirements.stream().filter(requirement -> requirement.coverage() == coverage).count();
    }

    public long conditionCount() {
        return requirements.stream().mapToLong(requirement -> requirement.conditions().size()).sum();
    }

    public long coveredConditionCount() {
        return requirements.stream().mapToLong(RequirementCoverage::coveredCount).sum();
    }

    public long uncoveredConditionCount() {
        return conditionCount() - coveredConditionCount();
    }
}
