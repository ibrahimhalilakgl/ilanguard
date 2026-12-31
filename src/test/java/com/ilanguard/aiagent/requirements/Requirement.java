package com.ilanguard.aiagent.requirements;

/**
 * Gereksinim dokümanındaki kimliği olan tek bir kural.
 *
 * @param id      dokümandaki kimlik (ör. {@code K3.2}, {@code A1})
 * @param section kuralın bulunduğu başlık (ör. "K3 – Fiyat anomali tespiti")
 * @param text    kuralın metni; tablodaki diğer sütunlar (bulgu kodu, düzey) sona eklenir
 */
public record Requirement(String id, String section, String text) {

    /** Kimliğin noktadan önceki kısmı: {@code K3.2} için {@code K3}, {@code A1} için {@code A1}. */
    public String group() {
        int dot = id.indexOf('.');
        return dot < 0 ? id : id.substring(0, dot);
    }
}
