package com.ilanguard.reference;

import java.math.BigDecimal;
import java.util.Optional;

import org.springframework.stereotype.Component;

import com.ilanguard.rules.ReferencePriceSource;

/**
 * Referans fiyatı veritabanından okur; marka ve modelde büyük/küçük harf ayrımı yapmaz.
 */
@Component
public class JpaReferencePriceSource implements ReferencePriceSource {

    private final ReferencePriceRepository repository;

    public JpaReferencePriceSource(ReferencePriceRepository repository) {
        this.repository = repository;
    }

    @Override
    public Optional<BigDecimal> findAveragePrice(String brand, String model, int modelYear) {
        if (brand == null || model == null) {
            return Optional.empty();
        }
        return repository
                .findByBrandIgnoreCaseAndModelIgnoreCaseAndModelYear(brand.strip(), model.strip(), modelYear)
                .map(ReferencePrice::getAveragePrice);
    }
}
