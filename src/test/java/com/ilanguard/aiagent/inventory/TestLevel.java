package com.ilanguard.aiagent.inventory;

/** Test katmanı; sınıf adının son ekinden belirlenir ({@code *Test}, {@code *IT}, {@code *E2E}). */
public enum TestLevel {

    UNIT("Birim", "Test"),
    INTEGRATION("Entegrasyon", "IT"),
    E2E("Uçtan uca", "E2E");

    private final String label;
    private final String classSuffix;

    TestLevel(String label, String classSuffix) {
        this.label = label;
        this.classSuffix = classSuffix;
    }

    public String label() {
        return label;
    }

    /** Sınıf adı bir test sınıfına ait değilse {@code null}. */
    public static TestLevel ofClassName(String className) {
        for (TestLevel level : values()) {
            if (className.endsWith(level.classSuffix)) {
                return level;
            }
        }
        return null;
    }
}
