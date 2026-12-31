package com.ilanguard.aiagent.requirements;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Ayrıştırıcı, depodaki gerçek gereksinim dokümanına karşı sınanır. Dokümana yeni bir kural eklenir ya da
 * tablo biçimi bozulursa bu testler bunu ajan çalışmadan önce, birim testi aşamasında yakalar.
 */
@DisplayName("Gereksinim dokümanı ayrıştırıcısı")
class RequirementsDocumentTest {

    private final RequirementsDocument document = RequirementsDocument.read(Path.of("docs", "gereksinimler.md"));

    @Test
    @DisplayName("Dokümandaki kimliği olan 25 kuralın tümü, doküman sırasıyla çıkarılır")
    void findsEveryRequirementInDocumentOrder() {
        assertThat(document.ids()).containsExactly(
                "K1.1", "K1.2", "K1.3",
                "K2.1", "K2.2", "K2.3", "K2.4", "K2.5",
                "K3.1", "K3.2", "K3.3",
                "D1", "D2", "D3",
                "A1", "A2", "A3",
                "G1", "G2", "G3", "G4", "G5",
                "R1",
                "W1", "W2");
    }

    @Test
    @DisplayName("Kuralın metni, bulunduğu başlık ve tablodaki diğer sütunlarla birlikte okunur")
    void readsTextSectionAndOtherColumns() {
        Requirement lowPrice = document.requirements().stream()
                .filter(requirement -> requirement.id().equals("K3.2")).findFirst().orElseThrow();

        assertThat(lowPrice.section()).isEqualTo("K3 – Fiyat anomali tespiti");
        assertThat(lowPrice.text())
                .contains("referans fiyatın %65'inden düşükse")
                .contains("PRICE_SUSPICIOUSLY_LOW")
                .contains("UYARI");
        assertThat(lowPrice.group()).isEqualTo("K3");
    }

    @Test
    @DisplayName("Geçerli bulgu kodları, ilan durumları ve hata kodları dokümandan toplanır")
    void collectsTheVocabularyUsedToCheckModelOutput() {
        assertThat(document.findingCodes()).containsExactlyInAnyOrder(
                "LICENSE_INVALID_FORMAT", "LICENSE_NOT_FOUND", "LICENSE_NOT_ACTIVE",
                "PRICE_NOT_POSITIVE", "MODEL_YEAR_OUT_OF_RANGE", "MILEAGE_NEGATIVE",
                "MILEAGE_TOO_HIGH_FOR_AGE", "MILEAGE_TOO_LOW_FOR_AGE",
                "NO_REFERENCE_PRICE", "PRICE_SUSPICIOUSLY_LOW", "PRICE_SUSPICIOUSLY_HIGH");
        assertThat(document.listingStatuses()).containsExactlyInAnyOrder("APPROVED", "FLAGGED", "REJECTED");
        assertThat(document.errorCodes()).containsExactlyInAnyOrder(
                "VALIDATION_FAILED", "MALFORMED_REQUEST", "INVALID_PARAMETER",
                "LISTING_NOT_FOUND", "LISTING_NOT_REVIEWABLE");
    }

    @Test
    @DisplayName("Test adındaki etiketler kurallara açılır: grup etiketi tüm alt kuralları kapsar")
    void expandsRequirementTagsFoundInTestNames() {
        assertThat(document.requirementsTaggedIn("K3: Referans fiyatın %65'i ve %135'i sınırdır"))
                .containsExactly("K3.1", "K3.2", "K3.3");
        assertThat(document.requirementsTaggedIn("K2.4–K2.5: Araç yaşına göre olağandışı kilometre"))
                .containsExactly("K2.4", "K2.5");
        assertThat(document.requirementsTaggedIn("R1/W1: SQL ve HTML içeren başlık düz metin olarak saklanır"))
                .containsExactly("R1", "W1");
        assertThat(document.requirementsTaggedIn("Fiyat, 1.000.000 TL referansa göre doğru sınıflandırılır")).isEmpty();
        assertThat(document.requirementsTaggedIn("Z9: dokümanda olmayan etiket")).isEmpty();
    }

    @Test
    @DisplayName("Kimliği olmayan tablo satırları ve düz metin kural sayılmaz")
    void ignoresRowsWithoutAnId() {
        RequirementsDocument parsed = RequirementsDocument.parse("""
                ## 5. Örnek
                | Kimlik | Kural |
                |---|---|
                | X1 | Birinci kural `KOD_BIR` |
                | Alan | açıklama |
                X2 satır içinde geçen kimlik kural değildir.
                """);

        assertThat(parsed.ids()).containsExactly("X1");
        assertThat(parsed.has("X1")).isTrue();
        assertThat(parsed.has("X2")).isFalse();
    }
}
