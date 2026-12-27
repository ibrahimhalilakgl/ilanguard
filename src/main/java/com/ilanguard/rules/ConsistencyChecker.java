package com.ilanguard.rules;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/**
 * İlan alanlarının kendi içinde tutarlı olup olmadığını denetler.
 * Olması imkânsız değerler ERROR, olağandışı ama mümkün değerler WARNING üretir.
 */
public class ConsistencyChecker {

    static final int MIN_MODEL_YEAR = 1950;
    static final int MAX_KM_PER_YEAR = 50_000;
    static final int MIN_KM_PER_YEAR = 1_000;
    static final int LOW_MILEAGE_MIN_AGE = 5;

    public List<Finding> check(BigDecimal price, int modelYear, int mileageKm, int currentYear) {
        List<Finding> findings = new ArrayList<>();

        if (price == null || price.signum() <= 0) {
            findings.add(Finding.PRICE_NOT_POSITIVE);
        }

        boolean modelYearValid = modelYear >= MIN_MODEL_YEAR && modelYear <= currentYear + 1;
        if (!modelYearValid) {
            findings.add(Finding.MODEL_YEAR_OUT_OF_RANGE);
        }

        if (mileageKm < 0) {
            findings.add(Finding.MILEAGE_NEGATIVE);
        } else if (modelYearValid) {
            // Gelecek yılın modeli henüz yaş almamıştır; long, çarpımın taşmasını önler.
            long age = Math.max(0, currentYear - modelYear);
            if (mileageKm > (age + 1) * MAX_KM_PER_YEAR) {
                findings.add(Finding.MILEAGE_TOO_HIGH_FOR_AGE);
            } else if (age >= LOW_MILEAGE_MIN_AGE && mileageKm < age * MIN_KM_PER_YEAR) {
                findings.add(Finding.MILEAGE_TOO_LOW_FOR_AGE);
            }
        }

        return findings;
    }
}
