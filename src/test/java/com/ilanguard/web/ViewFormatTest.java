package com.ilanguard.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.Instant;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class ViewFormatTest {

    private final ViewFormat format = new ViewFormat();

    @ParameterizedTest(name = "{0} -> {1}")
    @CsvSource(delimiter = '|', value = {
            "1060000     | 1.060.000 TL",
            "1060000.00  | 1.060.000 TL",
            "1060000.5   | 1.060.000,50 TL",
            "999.99      | 999,99 TL",
            "0.01        | 0,01 TL",
            "-5          | -5 TL"
    })
    @DisplayName("Fiyat Türkçe binlik ayraçla, kuruş yalnızca varsa yazılır")
    void formatsPrice(BigDecimal price, String expected) {
        assertThat(format.price(price)).isEqualTo(expected);
    }

    @Test
    @DisplayName("Kilometre binlik ayraçla yazılır")
    void formatsMileage() {
        assertThat(format.km(60_000)).isEqualTo("60.000 km");
        assertThat(format.km(0)).isEqualTo("0 km");
    }

    @Test
    @DisplayName("Zaman, sunucu nerede olursa olsun Türkiye saatiyle yazılır")
    void formatsInstantInTurkishTime() {
        assertThat(format.dateTime(Instant.parse("2026-12-28T17:15:00Z"))).isEqualTo("28.12.2026 20:15");
        assertThat(format.dateTime(Instant.parse("2026-12-31T21:30:00Z"))).isEqualTo("01.01.2027 00:30");
    }

    @Test
    @DisplayName("Boş zaman boş metin olarak yazılır")
    void formatsMissingInstantAsEmpty() {
        assertThat(format.dateTime(null)).isEmpty();
    }
}
