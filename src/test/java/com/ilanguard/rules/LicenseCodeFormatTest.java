package com.ilanguard.rules;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

class LicenseCodeFormatTest {

    @ParameterizedTest(name = "\"{0}\" geçerli")
    @ValueSource(strings = {"0100001", "3400123", "8199999", "0600000", " 3400123 ", "3400123\n"})
    @DisplayName("7 haneli ve il kodu 01–81 arasında olan kodlar geçerlidir")
    void acceptsWellFormedCodes(String code) {
        assertThat(LicenseCodeFormat.isValid(code)).isTrue();
    }

    @ParameterizedTest(name = "\"{0}\" geçersiz")
    @ValueSource(strings = {
            "0000001",      // il kodu 00
            "8200001",      // il kodu 82
            "9900001",      // il kodu 99
            "340012",       // 6 hane
            "34001234",     // 8 hane
            "34A0123",      // harf içeriyor
            "34-0123",      // ayraç içeriyor
            "34 00123",     // ortada boşluk
            "٣٤٠٠١٢٣",      // ASCII olmayan rakamlar
            "   "
    })
    @DisplayName("Biçime uymayan kodlar geçersizdir")
    void rejectsMalformedCodes(String code) {
        assertThat(LicenseCodeFormat.isValid(code)).isFalse();
    }

    @ParameterizedTest(name = "[{index}] boş değer geçersiz")
    @NullAndEmptySource
    @DisplayName("Boş veya null kod geçersizdir")
    void rejectsMissingCode(String code) {
        assertThat(LicenseCodeFormat.isValid(code)).isFalse();
    }

    @Test
    @DisplayName("Normalleştirme baştaki ve sondaki boşlukları atar")
    void normalizeStripsSurroundingWhitespace() {
        assertThat(LicenseCodeFormat.normalize("  3400123\t")).isEqualTo("3400123");
    }
}
