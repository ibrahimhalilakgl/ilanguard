package com.ilanguard.rules;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class ConsistencyCheckerTest {

    private static final int CURRENT_YEAR = 2026;
    private static final BigDecimal VALID_PRICE = new BigDecimal("900000");

    private final ConsistencyChecker checker = new ConsistencyChecker();

    @Test
    @DisplayName("Tutarlı bir ilan hiç bulgu üretmez")
    void consistentListingHasNoFindings() {
        assertThat(checker.check(VALID_PRICE, 2020, 85_000, CURRENT_YEAR)).isEmpty();
    }

    @Nested
    @DisplayName("Fiyat")
    class Price {

        @ParameterizedTest(name = "fiyat = {0}")
        @ValueSource(strings = {"0", "-1", "-0.01", "-900000"})
        @DisplayName("Sıfır veya negatif fiyat hata üretir")
        void nonPositivePriceIsAnError(BigDecimal price) {
            assertThat(checker.check(price, 2020, 85_000, CURRENT_YEAR))
                    .containsExactly(Finding.PRICE_NOT_POSITIVE);
        }

        @Test
        @DisplayName("Boş fiyat hata üretir")
        void missingPriceIsAnError() {
            assertThat(checker.check(null, 2020, 85_000, CURRENT_YEAR))
                    .containsExactly(Finding.PRICE_NOT_POSITIVE);
        }

        @Test
        @DisplayName("En küçük pozitif fiyat kabul edilir")
        void smallestPositivePriceIsAccepted() {
            assertThat(checker.check(new BigDecimal("0.01"), 2020, 85_000, CURRENT_YEAR)).isEmpty();
        }
    }

    @Nested
    @DisplayName("Model yılı")
    class ModelYear {

        @ParameterizedTest(name = "model yılı = {0}")
        @ValueSource(ints = {1950, 1951, 2025, 2026, 2027})
        @DisplayName("1950 ile gelecek yıl arasındaki model yılları geçerlidir")
        void yearsWithinRangeAreAccepted(int modelYear) {
            assertThat(checker.check(VALID_PRICE, modelYear, 0, CURRENT_YEAR))
                    .doesNotContain(Finding.MODEL_YEAR_OUT_OF_RANGE);
        }

        @ParameterizedTest(name = "model yılı = {0}")
        @ValueSource(ints = {1949, 1900, 0, -2020, 2028, 3000})
        @DisplayName("Aralık dışındaki model yılları hata üretir")
        void yearsOutsideRangeAreErrors(int modelYear) {
            assertThat(checker.check(VALID_PRICE, modelYear, 0, CURRENT_YEAR))
                    .containsExactly(Finding.MODEL_YEAR_OUT_OF_RANGE);
        }
    }

    @Nested
    @DisplayName("Kilometre")
    class Mileage {

        @ParameterizedTest(name = "kilometre = {0}")
        @ValueSource(ints = {-1, -85_000, Integer.MIN_VALUE})
        @DisplayName("Negatif kilometre hata üretir")
        void negativeMileageIsAnError(int mileageKm) {
            assertThat(checker.check(VALID_PRICE, 2020, mileageKm, CURRENT_YEAR))
                    .containsExactly(Finding.MILEAGE_NEGATIVE);
        }

        @ParameterizedTest(name = "kilometre = {0}")
        @ValueSource(ints = {0, 1})
        @DisplayName("Sıfır kilometre negatif sayılmaz; bu yılın modeli için hiç bulgu üretmez")
        void zeroMileageIsNotNegative(int mileageKm) {
            assertThat(checker.check(VALID_PRICE, CURRENT_YEAR, mileageKm, CURRENT_YEAR)).isEmpty();
        }

        @ParameterizedTest(name = "{0} model, {1} km -> yüksek kilometre uyarısı: {2}")
        @CsvSource({
                // yaş 0 (bu yılın modeli): sınır 50.000 km
                "2026, 50000,  false",
                "2026, 50001,  true",
                // gelecek yılın modeli de yaş 0 sayılır
                "2027, 50000,  false",
                "2027, 50001,  true",
                // yaş 4: sınır 250.000 km
                "2022, 250000, false",
                "2022, 250001, true",
                // yaş 6: sınır 350.000 km
                "2020, 350000, false",
                "2020, 350001, true"
        })
        @DisplayName("Yaş başına 50.000 km sınırı aşılırsa uyarı üretilir")
        void flagsImplausiblyHighMileage(int modelYear, int mileageKm, boolean expected) {
            List<Finding> findings = checker.check(VALID_PRICE, modelYear, mileageKm, CURRENT_YEAR);

            assertThat(findings.contains(Finding.MILEAGE_TOO_HIGH_FOR_AGE)).isEqualTo(expected);
        }

        @ParameterizedTest(name = "{0} model, {1} km -> düşük kilometre uyarısı: {2}")
        @CsvSource({
                // yaş 5: sınır 5.000 km
                "2021, 4999,  true",
                "2021, 5000,  false",
                // yaş 10: sınır 10.000 km
                "2016, 9999,  true",
                "2016, 10000, false",
                // yaş 4: kural henüz uygulanmaz
                "2022, 0,     false",
                "2026, 0,     false"
        })
        @DisplayName("5 yaş ve üzeri araçta yıl başına 1.000 km'nin altı uyarı üretir")
        void flagsSuspiciouslyLowMileage(int modelYear, int mileageKm, boolean expected) {
            List<Finding> findings = checker.check(VALID_PRICE, modelYear, mileageKm, CURRENT_YEAR);

            assertThat(findings.contains(Finding.MILEAGE_TOO_LOW_FOR_AGE)).isEqualTo(expected);
        }

        @Test
        @DisplayName("Çok büyük kilometre değeri taşma yapmadan uyarı üretir")
        void hugeMileageDoesNotOverflow() {
            assertThat(checker.check(VALID_PRICE, 1950, Integer.MAX_VALUE, CURRENT_YEAR))
                    .containsExactly(Finding.MILEAGE_TOO_HIGH_FOR_AGE);
        }

        @Test
        @DisplayName("Model yılı geçersizse yaşa bağlı kilometre kuralları çalışmaz")
        void mileageAgeRulesAreSkippedWhenModelYearIsInvalid() {
            assertThat(checker.check(VALID_PRICE, 1900, 9_000_000, CURRENT_YEAR))
                    .containsExactly(Finding.MODEL_YEAR_OUT_OF_RANGE);
        }
    }

    @Test
    @DisplayName("Birden fazla hata birlikte raporlanır")
    void reportsAllErrorsTogether() {
        assertThat(checker.check(BigDecimal.ZERO, 1800, -5, CURRENT_YEAR))
                .containsExactly(
                        Finding.PRICE_NOT_POSITIVE,
                        Finding.MODEL_YEAR_OUT_OF_RANGE,
                        Finding.MILEAGE_NEGATIVE);
    }
}
