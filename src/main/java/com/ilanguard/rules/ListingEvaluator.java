package com.ilanguard.rules;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Year;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Üç iş kuralını (yetki belgesi, veri tutarlılığı, fiyat anomalisi) bir ilana uygular
 * ve tüm bulguları tek bir değerlendirmede toplar.
 */
public class ListingEvaluator {

    private final LicenseRegistry licenseRegistry;
    private final ReferencePriceSource referencePrices;
    private final Clock clock;
    private final ConsistencyChecker consistencyChecker = new ConsistencyChecker();
    private final PriceAnomalyDetector priceAnomalyDetector = new PriceAnomalyDetector();

    public ListingEvaluator(LicenseRegistry licenseRegistry, ReferencePriceSource referencePrices, Clock clock) {
        this.licenseRegistry = licenseRegistry;
        this.referencePrices = referencePrices;
        this.clock = clock;
    }

    public Evaluation evaluate(ListingData listing) {
        List<Finding> findings = new ArrayList<>();

        checkLicense(listing.licenseCode()).ifPresent(findings::add);

        int currentYear = Year.now(clock).getValue();
        List<Finding> consistency = consistencyChecker.check(
                listing.price(), listing.modelYear(), listing.mileageKm(), currentYear);
        findings.addAll(consistency);

        // Fiyat ya da model yılı geçersizse piyasayla karşılaştırmanın anlamı yoktur.
        boolean comparable = !consistency.contains(Finding.PRICE_NOT_POSITIVE)
                && !consistency.contains(Finding.MODEL_YEAR_OUT_OF_RANGE);
        if (comparable) {
            checkPrice(listing).ifPresent(findings::add);
        }

        return Evaluation.of(findings);
    }

    private Optional<Finding> checkLicense(String licenseCode) {
        if (!LicenseCodeFormat.isValid(licenseCode)) {
            return Optional.of(Finding.LICENSE_INVALID_FORMAT);
        }
        Optional<LicenseStatus> status = licenseRegistry.findStatus(LicenseCodeFormat.normalize(licenseCode));
        if (status.isEmpty()) {
            return Optional.of(Finding.LICENSE_NOT_FOUND);
        }
        if (status.get() != LicenseStatus.ACTIVE) {
            return Optional.of(Finding.LICENSE_NOT_ACTIVE);
        }
        return Optional.empty();
    }

    private Optional<Finding> checkPrice(ListingData listing) {
        Optional<BigDecimal> reference = referencePrices.findAveragePrice(
                listing.brand(), listing.model(), listing.modelYear());
        if (reference.isEmpty()) {
            return Optional.of(Finding.NO_REFERENCE_PRICE);
        }
        return switch (priceAnomalyDetector.evaluate(listing.price(), reference.get())) {
            case SUSPICIOUSLY_LOW -> Optional.of(Finding.PRICE_SUSPICIOUSLY_LOW);
            case SUSPICIOUSLY_HIGH -> Optional.of(Finding.PRICE_SUSPICIOUSLY_HIGH);
            case NORMAL -> Optional.empty();
        };
    }
}
