package com.ilanguard.rules;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class FindingTest {

    @ParameterizedTest
    @EnumSource(Finding.class)
    @DisplayName("Her bulgunun bir önem düzeyi ve kullanıcıya gösterilecek açıklaması vardır")
    void everyFindingHasSeverityAndMessage(Finding finding) {
        assertThat(finding.severity()).isNotNull();
        assertThat(finding.message()).isNotBlank();
    }

    @ParameterizedTest
    @EnumSource(ListingStatus.class)
    @DisplayName("Her ilan durumunun kullanıcıya gösterilecek bir adı vardır")
    void everyStatusHasLabel(ListingStatus status) {
        assertThat(status.label()).isNotBlank();
    }

    @ParameterizedTest
    @EnumSource(Severity.class)
    @DisplayName("Her önem düzeyinin kullanıcıya gösterilecek bir adı vardır")
    void everySeverityHasLabel(Severity severity) {
        assertThat(severity.label()).isNotBlank();
    }

    @Test
    @DisplayName("D1–D3: Durum bulguların en yüksek önem düzeyinden türer")
    void statusFollowsHighestSeverity() {
        assertThat(Evaluation.of(List.of()).status()).isEqualTo(ListingStatus.APPROVED);
        assertThat(Evaluation.of(List.of(Finding.NO_REFERENCE_PRICE)).status()).isEqualTo(ListingStatus.FLAGGED);
        assertThat(Evaluation.of(List.of(Finding.NO_REFERENCE_PRICE, Finding.MILEAGE_NEGATIVE)).status())
                .isEqualTo(ListingStatus.REJECTED);
    }
}
