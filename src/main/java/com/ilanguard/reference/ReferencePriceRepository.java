package com.ilanguard.reference;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

public interface ReferencePriceRepository extends JpaRepository<ReferencePrice, Long> {

    Optional<ReferencePrice> findByBrandIgnoreCaseAndModelIgnoreCaseAndModelYear(
            String brand, String model, int modelYear);
}
