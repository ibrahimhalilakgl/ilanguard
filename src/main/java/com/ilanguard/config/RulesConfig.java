package com.ilanguard.config;

import java.time.Clock;
import java.time.ZoneId;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import com.ilanguard.rules.LicenseRegistry;
import com.ilanguard.rules.ListingEvaluator;
import com.ilanguard.rules.ReferencePriceSource;

/**
 * İş kuralları Spring'den bağımsız düz Java sınıflarıdır; burada uygulamaya bağlanır.
 */
@Configuration(proxyBeanMethods = false)
public class RulesConfig {

    /** "İçinde bulunulan yıl" sunucunun değil Türkiye'nin saatine göre belirlenir. */
    @Bean
    Clock clock() {
        return Clock.system(ZoneId.of("Europe/Istanbul"));
    }

    @Bean
    ListingEvaluator listingEvaluator(LicenseRegistry licenseRegistry, ReferencePriceSource referencePrices,
            Clock clock) {
        return new ListingEvaluator(licenseRegistry, referencePrices, clock);
    }
}
