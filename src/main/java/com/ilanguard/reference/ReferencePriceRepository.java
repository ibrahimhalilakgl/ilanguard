package com.ilanguard.reference;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface ReferencePriceRepository extends JpaRepository<ReferencePrice, Long> {

    Optional<ReferencePrice> findByBrandIgnoreCaseAndModelIgnoreCaseAndModelYear(
            String brand, String model, int modelYear);

    @Query("select distinct r.brand from ReferencePrice r order by r.brand")
    List<String> findDistinctBrands();

    @Query("select distinct r.model from ReferencePrice r order by r.model")
    List<String> findDistinctModels();
}
