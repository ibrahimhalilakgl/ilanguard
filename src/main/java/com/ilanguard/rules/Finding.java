package com.ilanguard.rules;

/**
 * Bir ilanın değerlendirilmesinde ortaya çıkabilecek bulgular.
 */
public enum Finding {

    LICENSE_INVALID_FORMAT(Severity.ERROR, "Yetki belgesi kodunun biçimi geçersiz"),
    LICENSE_NOT_FOUND(Severity.ERROR, "Yetki belgesi kayıtlarda bulunamadı"),
    LICENSE_NOT_ACTIVE(Severity.ERROR, "Yetki belgesi aktif değil"),

    PRICE_NOT_POSITIVE(Severity.ERROR, "Fiyat sıfırdan büyük olmalı"),
    MODEL_YEAR_OUT_OF_RANGE(Severity.ERROR, "Model yılı geçerli aralığın dışında"),
    MILEAGE_NEGATIVE(Severity.ERROR, "Kilometre negatif olamaz"),
    MILEAGE_TOO_HIGH_FOR_AGE(Severity.WARNING, "Kilometre araç yaşına göre olağandışı yüksek"),
    MILEAGE_TOO_LOW_FOR_AGE(Severity.WARNING, "Kilometre araç yaşına göre olağandışı düşük"),

    PRICE_SUSPICIOUSLY_LOW(Severity.WARNING, "Fiyat piyasa ortalamasının %35'inden fazla altında"),
    PRICE_SUSPICIOUSLY_HIGH(Severity.WARNING, "Fiyat piyasa ortalamasının %35'inden fazla üstünde"),
    NO_REFERENCE_PRICE(Severity.WARNING, "Bu araç için referans fiyat bulunamadı");

    private final Severity severity;
    private final String message;

    Finding(Severity severity, String message) {
        this.severity = severity;
        this.message = message;
    }

    public Severity severity() {
        return severity;
    }

    public String message() {
        return message;
    }
}
