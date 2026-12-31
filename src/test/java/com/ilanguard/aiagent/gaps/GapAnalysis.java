package com.ilanguard.aiagent.gaps;

import java.util.List;

/**
 * Eksik test analizinin sonucu.
 *
 * @param requirements            her gereksinim için kapsam değerlendirmesi, doküman sırasıyla
 * @param inventedReferences      modelin atıf yaptığı ama depoda bulunmayan testler; kod tarafından ayıklanır
 * @param unanalyzedRequirements  modelin değerlendirmediği gereksinimler; boş değilse analiz eksiktir
 * @param repairRounds            modele kaç kez tamamlama isteği gönderildiği
 */
public record GapAnalysis(
        List<RequirementCoverage> requirements,
        List<String> inventedReferences,
        List<String> unanalyzedRequirements,
        int repairRounds) {

    /** Kapsam düzeyleri ve raporda görünen adları. */
    public enum Coverage {
        FULL("Tam"), PARTIAL("Kısmi"), NONE("Yok");

        private final String label;

        Coverage(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    /**
     * @param coveredBy   gereksinimi sınayan mevcut testler ({@code SinifAdi#yontemAdi}); hepsi envanterde vardır
     * @param taggedTests adında bu gereksinimin kimliği geçen testler; modelden bağımsız, kodla bulunur
     * @param notes       kodun modelin değerlendirmesinde bulduğu tutarsızlıklar
     */
    public record RequirementCoverage(String requirementId, Coverage coverage, List<String> coveredBy,
                                      List<MissingTest> missing, List<String> taggedTests, List<String> notes) {
    }

    /**
     * Yazılması önerilen, mevcut testlerde bulunmayan bir test durumu.
     *
     * @param level    önerilen katman: UNIT, INTEGRATION ya da E2E
     * @param priority HIGH, MEDIUM ya da LOW
     * @param reason   mevcut testlerin bu durumu neden kapsamadığı
     */
    public record MissingTest(String title, String level, String priority, String reason) {
    }

    public boolean complete() {
        return unanalyzedRequirements.isEmpty();
    }

    public long count(Coverage coverage) {
        return requirements.stream().filter(requirement -> requirement.coverage() == coverage).count();
    }

    public long missingTestCount() {
        return requirements.stream().mapToLong(requirement -> requirement.missing().size()).sum();
    }
}
