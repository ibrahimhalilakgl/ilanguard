package com.ilanguard.aiagent.inventory;

/**
 * Mevcut bir test yöntemi.
 *
 * @param displayName   {@code @DisplayName} metni; yoksa yöntem adı
 * @param parameterized {@code @ParameterizedTest} ise {@code true}
 */
public record TestCaseInfo(TestLevel level, String className, String methodName, String displayName,
                           boolean parameterized) {

    /** Testin tekil adı: {@code SinifAdi#yontemAdi}. Dil modeli testlere bu adla atıf yapar. */
    public String ref() {
        return className + "#" + methodName;
    }
}
