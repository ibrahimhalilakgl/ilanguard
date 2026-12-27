package com.ilanguard.rules;

import java.math.BigDecimal;
import java.util.Optional;

/**
 * Bir aracın referans piyasa fiyatına erişim.
 */
public interface ReferencePriceSource {

    Optional<BigDecimal> findAveragePrice(String brand, String model, int modelYear);
}
