package com.ilanguard.rules;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.math.BigDecimal;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class PriceAnomalyDetectorTest {

    private static final BigDecimal REFERENCE = new BigDecimal("1000000");

    private final PriceAnomalyDetector detector = new PriceAnomalyDetector();

    @ParameterizedTest(name = "{0} TL -> {1}")
    @CsvSource({
            "1000000,    NORMAL",
            "650000,     NORMAL",
            "649999.99,  SUSPICIOUSLY_LOW",
            "1350000,    NORMAL",
            "1350000.01, SUSPICIOUSLY_HIGH",
            "1,          SUSPICIOUSLY_LOW",
            "5000000,    SUSPICIOUSLY_HIGH"
    })
    @DisplayName("Fiyat, 1.000.000 TL referansa göre doğru sınıflandırılır")
    void classifiesPriceAgainstReference(BigDecimal price, PriceVerdict expected) {
        assertThat(detector.evaluate(price, REFERENCE)).isEqualTo(expected);
    }

    @ParameterizedTest(name = "fiyat = {0}")
    @ValueSource(strings = {"0", "-1", "-250000"})
    @DisplayName("Sıfır veya negatif fiyat reddedilir")
    void rejectsNonPositivePrice(BigDecimal price) {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> detector.evaluate(price, REFERENCE))
                .withMessageContaining("price");
    }

    @Test
    @DisplayName("Boş fiyat reddedilir")
    void rejectsNullPrice() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> detector.evaluate(null, REFERENCE));
    }

    @ParameterizedTest(name = "referans = {0}")
    @ValueSource(strings = {"0", "-1000000"})
    @DisplayName("Sıfır veya negatif referans fiyat reddedilir")
    void rejectsNonPositiveReference(BigDecimal reference) {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> detector.evaluate(new BigDecimal("500000"), reference))
                .withMessageContaining("referencePrice");
    }

    @Test
    @DisplayName("Yalnızca NORMAL dışındaki sonuçlar anomali sayılır")
    void onlyNonNormalVerdictsAreAnomalies() {
        assertThat(PriceVerdict.NORMAL.isAnomaly()).isFalse();
        assertThat(PriceVerdict.SUSPICIOUSLY_LOW.isAnomaly()).isTrue();
        assertThat(PriceVerdict.SUSPICIOUSLY_HIGH.isAnomaly()).isTrue();
    }
}
