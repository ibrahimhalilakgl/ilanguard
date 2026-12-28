package com.ilanguard.rules;

/**
 * Bir bulgunun ilan durumuna etkisi: ERROR ilanı reddettirir, WARNING admin onayına düşürür.
 */
public enum Severity {

    WARNING("Uyarı"),
    ERROR("Hata");

    private final String label;

    Severity(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
