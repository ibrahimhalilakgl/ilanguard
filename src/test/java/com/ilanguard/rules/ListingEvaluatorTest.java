package com.ilanguard.rules;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class ListingEvaluatorTest {

    private static final String LICENSE = "3400123";
    private static final BigDecimal REFERENCE = new BigDecimal("1000000");
    private static final Clock YEAR_2026 = Clock.fixed(Instant.parse("2026-06-15T10:00:00Z"), ZoneOffset.UTC);

    @Mock
    private LicenseRegistry licenseRegistry;

    @Mock
    private ReferencePriceSource referencePrices;

    private ListingEvaluator evaluator;

    @BeforeEach
    void setUp() {
        evaluator = new ListingEvaluator(licenseRegistry, referencePrices, YEAR_2026);
        // Varsayılan dünya: yetki belgesi aktif, referans fiyat 1.000.000 TL.
        lenient().when(licenseRegistry.findStatus(LICENSE)).thenReturn(Optional.of(LicenseStatus.ACTIVE));
        lenient().when(referencePrices.findAveragePrice("Renault", "Clio", 2020)).thenReturn(Optional.of(REFERENCE));
    }

    @Test
    @DisplayName("Tüm kurallardan geçen ilan onaylanır")
    void cleanListingIsApproved() {
        Evaluation evaluation = evaluator.evaluate(listing(LICENSE, 2020, 85_000, "950000"));

        assertThat(evaluation.status()).isEqualTo(ListingStatus.APPROVED);
        assertThat(evaluation.findings()).isEmpty();
    }

    @Test
    @DisplayName("Biçimi geçersiz yetki belgesi ilanı reddettirir ve kayıtlara hiç bakılmaz")
    void malformedLicenseIsRejectedWithoutRegistryLookup() {
        Evaluation evaluation = evaluator.evaluate(listing("34-ABC", 2020, 85_000, "950000"));

        assertThat(evaluation.status()).isEqualTo(ListingStatus.REJECTED);
        assertThat(evaluation.findings()).containsExactly(Finding.LICENSE_INVALID_FORMAT);
        verifyNoInteractions(licenseRegistry);
    }

    @Test
    @DisplayName("Kayıtlarda olmayan yetki belgesi ilanı reddettirir")
    void unknownLicenseIsRejected() {
        when(licenseRegistry.findStatus("0600999")).thenReturn(Optional.empty());

        Evaluation evaluation = evaluator.evaluate(listing("0600999", 2020, 85_000, "950000"));

        assertThat(evaluation.status()).isEqualTo(ListingStatus.REJECTED);
        assertThat(evaluation.findings()).containsExactly(Finding.LICENSE_NOT_FOUND);
    }

    @Test
    @DisplayName("Askıya alınmış yetki belgesi ilanı reddettirir")
    void suspendedLicenseIsRejected() {
        when(licenseRegistry.findStatus(LICENSE)).thenReturn(Optional.of(LicenseStatus.SUSPENDED));

        Evaluation evaluation = evaluator.evaluate(listing(LICENSE, 2020, 85_000, "950000"));

        assertThat(evaluation.status()).isEqualTo(ListingStatus.REJECTED);
        assertThat(evaluation.findings()).containsExactly(Finding.LICENSE_NOT_ACTIVE);
    }

    @Test
    @DisplayName("İptal edilmiş yetki belgesi ilanı reddettirir")
    void cancelledLicenseIsRejected() {
        when(licenseRegistry.findStatus(LICENSE)).thenReturn(Optional.of(LicenseStatus.CANCELLED));

        Evaluation evaluation = evaluator.evaluate(listing(LICENSE, 2020, 85_000, "950000"));

        assertThat(evaluation.findings()).containsExactly(Finding.LICENSE_NOT_ACTIVE);
    }

    @Test
    @DisplayName("Yetki belgesi kodu kayıtlarda boşlukları atılmış hâliyle aranır")
    void licenseIsLookedUpNormalized() {
        Evaluation evaluation = evaluator.evaluate(listing("  3400123 ", 2020, 85_000, "950000"));

        assertThat(evaluation.status()).isEqualTo(ListingStatus.APPROVED);
        verify(licenseRegistry).findStatus(LICENSE);
    }

    @Test
    @DisplayName("Piyasanın çok altındaki fiyat ilanı şüpheli olarak işaretler")
    void suspiciouslyLowPriceIsFlagged() {
        Evaluation evaluation = evaluator.evaluate(listing(LICENSE, 2020, 85_000, "400000"));

        assertThat(evaluation.status()).isEqualTo(ListingStatus.FLAGGED);
        assertThat(evaluation.findings()).containsExactly(Finding.PRICE_SUSPICIOUSLY_LOW);
    }

    @Test
    @DisplayName("Piyasanın çok üstündeki fiyat ilanı şüpheli olarak işaretler")
    void suspiciouslyHighPriceIsFlagged() {
        Evaluation evaluation = evaluator.evaluate(listing(LICENSE, 2020, 85_000, "1800000"));

        assertThat(evaluation.status()).isEqualTo(ListingStatus.FLAGGED);
        assertThat(evaluation.findings()).containsExactly(Finding.PRICE_SUSPICIOUSLY_HIGH);
    }

    @Test
    @DisplayName("Referans fiyatı olmayan araç admin onayına düşer")
    void missingReferencePriceIsFlagged() {
        when(referencePrices.findAveragePrice("Renault", "Clio", 2018)).thenReturn(Optional.empty());

        Evaluation evaluation = evaluator.evaluate(listing(LICENSE, 2018, 120_000, "700000"));

        assertThat(evaluation.status()).isEqualTo(ListingStatus.FLAGGED);
        assertThat(evaluation.findings()).containsExactly(Finding.NO_REFERENCE_PRICE);
    }

    @Test
    @DisplayName("Olağandışı kilometre ilanı şüpheli olarak işaretler")
    void implausibleMileageIsFlagged() {
        Evaluation evaluation = evaluator.evaluate(listing(LICENSE, 2020, 900_000, "950000"));

        assertThat(evaluation.status()).isEqualTo(ListingStatus.FLAGGED);
        assertThat(evaluation.findings()).containsExactly(Finding.MILEAGE_TOO_HIGH_FOR_AGE);
    }

    @Test
    @DisplayName("Geçersiz fiyatta piyasa karşılaştırması yapılmaz")
    void priceComparisonIsSkippedWhenPriceIsInvalid() {
        Evaluation evaluation = evaluator.evaluate(listing(LICENSE, 2020, 85_000, "-5"));

        assertThat(evaluation.status()).isEqualTo(ListingStatus.REJECTED);
        assertThat(evaluation.findings()).containsExactly(Finding.PRICE_NOT_POSITIVE);
        verify(referencePrices, never()).findAveragePrice(any(), any(), anyInt());
    }

    @Test
    @DisplayName("Geçersiz model yılında piyasa karşılaştırması yapılmaz")
    void priceComparisonIsSkippedWhenModelYearIsInvalid() {
        Evaluation evaluation = evaluator.evaluate(listing(LICENSE, 1900, 85_000, "950000"));

        assertThat(evaluation.findings()).containsExactly(Finding.MODEL_YEAR_OUT_OF_RANGE);
        verify(referencePrices, never()).findAveragePrice(any(), any(), anyInt());
    }

    @Test
    @DisplayName("Hata ve uyarı birlikteyse ilan reddedilir ve tüm bulgular raporlanır")
    void errorsOutweighWarnings() {
        when(licenseRegistry.findStatus(LICENSE)).thenReturn(Optional.of(LicenseStatus.SUSPENDED));

        Evaluation evaluation = evaluator.evaluate(listing(LICENSE, 2020, 900_000, "400000"));

        assertThat(evaluation.status()).isEqualTo(ListingStatus.REJECTED);
        assertThat(evaluation.findings()).containsExactly(
                Finding.LICENSE_NOT_ACTIVE,
                Finding.MILEAGE_TOO_HIGH_FOR_AGE,
                Finding.PRICE_SUSPICIOUSLY_LOW);
    }

    @Test
    @DisplayName("Model yılı sınırı saatin gösterdiği yıla göre hesaplanır")
    void modelYearLimitFollowsTheClock() {
        when(referencePrices.findAveragePrice("Renault", "Clio", 2027)).thenReturn(Optional.of(REFERENCE));

        Evaluation nextYearModel = evaluator.evaluate(listing(LICENSE, 2027, 0, "950000"));
        Evaluation twoYearsAhead = evaluator.evaluate(listing(LICENSE, 2028, 0, "950000"));

        assertThat(nextYearModel.status()).isEqualTo(ListingStatus.APPROVED);
        assertThat(twoYearsAhead.findings()).containsExactly(Finding.MODEL_YEAR_OUT_OF_RANGE);
    }

    @Test
    @DisplayName("Yıl koda sabit yazılamaz: saat başka bir yılı gösterince model yılı sınırı ve araç yaşı da değişir")
    void yearDependentRulesMoveWithTheClock() {
        Clock year2030 = Clock.fixed(Instant.parse("2030-03-01T10:00:00Z"), ZoneOffset.UTC);
        ListingEvaluator inYear2030 = new ListingEvaluator(licenseRegistry, referencePrices, year2030);
        when(referencePrices.findAveragePrice("Renault", "Clio", 2031)).thenReturn(Optional.of(REFERENCE));
        when(referencePrices.findAveragePrice("Renault", "Clio", 2025)).thenReturn(Optional.of(REFERENCE));

        // 2030'da gelecek yılın modeli (2031) geçerlidir; 2026'ya göre aralık dışı olurdu.
        Evaluation nextYearModel = inYear2030.evaluate(listing(LICENSE, 2031, 0, "950000"));
        // 2025 model araç 2030'da 5 yaşındadır: 300.000 km tam sınırdadır, 4.999 km olağandışı düşüktür.
        // 2026'ya göre 1 yaşında sayılır, 300.000 km olağandışı yüksek, 4.999 km olağan olurdu.
        Evaluation atUpperMileageLimit = inYear2030.evaluate(listing(LICENSE, 2025, 300_000, "950000"));
        Evaluation belowLowerMileageLimit = inYear2030.evaluate(listing(LICENSE, 2025, 4_999, "950000"));

        assertThat(nextYearModel.status()).isEqualTo(ListingStatus.APPROVED);
        assertThat(atUpperMileageLimit.findings()).isEmpty();
        assertThat(belowLowerMileageLimit.findings()).containsExactly(Finding.MILEAGE_TOO_LOW_FOR_AGE);
    }

    private static ListingData listing(String licenseCode, int modelYear, int mileageKm, String price) {
        return new ListingData(licenseCode, "Renault", "Clio", modelYear, mileageKm, new BigDecimal(price));
    }
}
