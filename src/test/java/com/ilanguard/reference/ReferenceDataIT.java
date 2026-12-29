package com.ilanguard.reference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

import com.ilanguard.rules.LicenseRegistry;
import com.ilanguard.rules.LicenseStatus;
import com.ilanguard.rules.ReferencePriceSource;
import com.ilanguard.support.IntegrationTestBase;

/**
 * Kuralların veri kaynakları gerçek PostgreSQL üzerinde: Flyway göçleri, örnek veriler,
 * şema kısıtları ve kuralların kullandığı bağdaştırıcılar (yetki belgesi kayıtları, referans fiyatlar).
 */
class ReferenceDataIT extends IntegrationTestBase {

    @Autowired
    private LicenseRegistry licenseRegistry;

    @Autowired
    private ReferencePriceSource referencePrices;

    @Autowired
    private ReferencePriceRepository referencePriceRepository;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    @DisplayName("Flyway göçleri sırayla ve başarıyla uygulanmıştır")
    void migrationsAreApplied() {
        List<Map<String, Object>> applied = jdbc.queryForList(
                "select version, success from flyway_schema_history where version is not null order by installed_rank");

        assertThat(applied).extracting(row -> row.get("version")).containsExactly("1", "2");
        assertThat(applied).extracting(row -> row.get("success")).containsOnly(true);
    }

    @ParameterizedTest(name = "{0} → {1}")
    @CsvSource({"3400123, ACTIVE", "0600456, ACTIVE", "3500789, ACTIVE", "0100321, SUSPENDED", "6100654, CANCELLED"})
    @DisplayName("K1.2–K1.3: Kayıtlı yetki belgesinin durumu veritabanından okunur")
    void licenseStatusIsReadFromTheDatabase(String code, LicenseStatus expected) {
        assertThat(licenseRegistry.findStatus(code)).contains(expected);
    }

    @Test
    @DisplayName("K1.2: Kayıtlarda olmayan yetki belgesi bulunamaz")
    void unknownLicenseIsNotFound() {
        assertThat(licenseRegistry.findStatus("0600999")).isEmpty();
    }

    @ParameterizedTest(name = "{0} {1} {2} → {3} TL")
    @CsvSource({
            "Renault,    Clio,    2022, 1060000",
            "Fiat,       Egea,    2022,  940000",
            "Volkswagen, Passat,  2022, 2000000",
            "RENAULT,    clio,    2022, 1060000",
            "toyota,     COROLLA, 2020, 1150000"})
    @DisplayName("K3.1: Referans fiyat marka, model ve model yılına göre, harf büyüklüğüne bakılmadan bulunur")
    void referencePriceIsFound(String brand, String model, int modelYear, String expectedPrice) {
        assertThat(referencePrices.findAveragePrice(brand, model, modelYear))
                .hasValueSatisfying(price -> assertThat(price).isEqualByComparingTo(expectedPrice));
    }

    @Test
    @DisplayName("K3.1: Baştaki ve sondaki boşluklar referans fiyat aramasını etkilemez")
    void referencePriceLookupIgnoresSurroundingWhitespace() {
        assertThat(referencePrices.findAveragePrice("  Renault ", " Clio  ", 2022)).isPresent();
    }

    @ParameterizedTest(name = "{0} {1} {2}")
    @CsvSource({"Renault, Clio, 2019", "Renault, Clio, 2026", "Renault, Megane, 2022", "Tofaş, Şahin, 2022"})
    @DisplayName("K3.1: Kayıtlı olmayan marka, model ya da model yılı için referans fiyat yoktur")
    void referencePriceIsMissingForUnknownVehicle(String brand, String model, int modelYear) {
        assertThat(referencePrices.findAveragePrice(brand, model, modelYear)).isEmpty();
    }

    @Test
    @DisplayName("Form önerileri: marka ve modeller tekrarsız ve sıralı gelir")
    void distinctBrandsAndModelsAreSorted() {
        assertThat(referencePriceRepository.findDistinctBrands())
                .containsExactly("Fiat", "Renault", "Toyota", "Volkswagen");
        assertThat(referencePriceRepository.findDistinctModels())
                .containsExactly("Clio", "Corolla", "Egea", "Passat");
    }

    @Test
    @DisplayName("Şema kısıtı: aynı marka, model ve model yılı için ikinci bir referans fiyat eklenemez")
    void duplicateReferencePriceViolatesUniqueConstraint() {
        assertThatThrownBy(() -> jdbc.update(
                "insert into reference_price (brand, model, model_year, average_price) values (?, ?, ?, ?)",
                "Renault", "Clio", 2022, 1))
                .isInstanceOf(DataIntegrityViolationException.class);

        assertThat(referencePriceRepository.count()).isEqualTo(24);
    }

    @Test
    @DisplayName("Şema kısıtı: var olmayan bir ilana bulgu eklenemez")
    void findingRequiresAnExistingListing() {
        assertThatThrownBy(() -> jdbc.update(
                "insert into listing_finding (listing_id, finding) values (?, ?)", Long.MAX_VALUE, "LICENSE_NOT_FOUND"))
                .isInstanceOf(DataIntegrityViolationException.class);
    }
}
