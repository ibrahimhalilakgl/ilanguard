package com.ilanguard.rules;

import java.math.BigDecimal;

/**
 * İlan fiyatını referans piyasa fiyatıyla karşılaştırır.
 * Fiyat referansın %35'inden fazla altında ya da üstündeyse anomali sayılır;
 * tam sınır değerleri (referansın %65'i ve %135'i) normal kabul edilir.
 */
public class PriceAnomalyDetector {

    static final BigDecimal TOLERANCE = new BigDecimal("0.35");

    public PriceVerdict evaluate(BigDecimal price, BigDecimal referencePrice) {
        requirePositive(price, "price");
        requirePositive(referencePrice, "referencePrice");

        BigDecimal lowerBound = referencePrice.multiply(BigDecimal.ONE.subtract(TOLERANCE));
        BigDecimal upperBound = referencePrice.multiply(BigDecimal.ONE.add(TOLERANCE));

        if (price.compareTo(lowerBound) <= 0) {
            return PriceVerdict.SUSPICIOUSLY_LOW;
        }
        if (price.compareTo(upperBound) > 0) {
            return PriceVerdict.SUSPICIOUSLY_HIGH;
        }
        return PriceVerdict.NORMAL;
    }

    private static void requirePositive(BigDecimal value, String name) {
        if (value == null || value.signum() <= 0) {
            throw new IllegalArgumentException(name + " must be positive");
        }
    }
}
