package com.ilanguard.aiagent.execution;

/**
 * Başarısız bir senaryonun değerlendirmesi.
 *
 * @param verdict          başarısızlığın kaynağı
 * @param cause            olası neden (loglara ve yanıta dayanarak)
 * @param evidence         nedeni destekleyen, yanıttan ya da logdan alınmış kanıt
 * @param requirementQuote "senaryo hatası" hükmünün dayandığı, gereksinim dokümanından aynen alınmış cümle
 * @param suggestion       düzeltme önerisi
 * @param note             kodun, modelin hükmünü değiştirdiği ya da tamamladığı durumda açıklaması; yoksa {@code null}
 */
public record Diagnosis(Verdict verdict, String cause, String evidence, String requirementQuote, String suggestion,
                        String note) {

    /** Başarısızlığın kaynağı ve raporda görünen adı. */
    public enum Verdict {
        /** Uygulamanın davranışı gereksinimlere aykırı. Aşamayı başarısız kılar. */
        APPLICATION_DEFECT("Uygulama hatası"),
        /** Uygulama doğru davranıyor; dil modelinin ürettiği senaryonun beklentisi yanlış. Aşamayı başarısız kılmaz. */
        SCENARIO_ERROR("Senaryo hatası"),
        /** Karar verilemedi. Güvenli tarafta kalınır: aşamayı başarısız kılar. */
        INCONCLUSIVE("Belirsiz");

        private final String label;

        Verdict(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    public boolean failsTheStage() {
        return verdict != Verdict.SCENARIO_ERROR;
    }
}
