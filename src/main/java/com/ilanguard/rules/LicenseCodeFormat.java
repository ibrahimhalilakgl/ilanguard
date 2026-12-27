package com.ilanguard.rules;

import java.util.regex.Pattern;

/**
 * Yetki belgesi kodunun biçim kuralı: tam 7 rakam, ilk iki hane 01–81 arası il kodu.
 * Baştaki ve sondaki boşluklar değerlendirmeden önce atılır.
 */
public final class LicenseCodeFormat {

    private static final Pattern SEVEN_DIGITS = Pattern.compile("[0-9]{7}");
    private static final int FIRST_PROVINCE = 1;
    private static final int LAST_PROVINCE = 81;

    private LicenseCodeFormat() {
    }

    public static boolean isValid(String code) {
        if (code == null) {
            return false;
        }
        String normalized = normalize(code);
        if (!SEVEN_DIGITS.matcher(normalized).matches()) {
            return false;
        }
        int province = Integer.parseInt(normalized.substring(0, 2));
        return province >= FIRST_PROVINCE && province <= LAST_PROVINCE;
    }

    public static String normalize(String code) {
        return code.strip();
    }
}
