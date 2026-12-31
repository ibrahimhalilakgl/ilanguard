package com.ilanguard.aiagent.inventory;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("Test envanteri")
class TestInventoryTest {

    private static final String EXCLUDED = "com/ilanguard/aiagent";

    @Test
    @DisplayName("Test, parametreli test ve adı olmayan test kaynak koddan çıkarılır")
    void extractsTestsFromSource() {
        String source = """
                class OrnekTest {

                    private void yardimci() {
                    }

                    @Test
                    @DisplayName("K3.2: Düşük fiyat \\"şüpheli\\" sayılır")
                    void flagsLowPrice() {
                    }

                    @ParameterizedTest(name = "{0} TL -> {1}")
                    @CsvSource({
                            "650000, NORMAL",
                            "649999.99, SUSPICIOUSLY_LOW"
                    })
                    @DisplayName("Sınır değerleri")
                    void classifiesBoundaries(BigDecimal price, String expected) {
                    }

                    @Test
                    void adsizTest() throws Exception {
                    }

                    static Stream<Arguments> veriler() {
                        return Stream.of();
                    }
                }
                """;

        List<TestCaseInfo> tests = TestInventory.testsIn(TestLevel.UNIT, "OrnekTest", source);

        assertThat(tests).containsExactly(
                new TestCaseInfo(TestLevel.UNIT, "OrnekTest", "flagsLowPrice",
                        "K3.2: Düşük fiyat \"şüpheli\" sayılır", false),
                new TestCaseInfo(TestLevel.UNIT, "OrnekTest", "classifiesBoundaries", "Sınır değerleri", true),
                new TestCaseInfo(TestLevel.UNIT, "OrnekTest", "adsizTest", "adsizTest", false));
        assertThat(tests.getFirst().ref()).isEqualTo("OrnekTest#flagsLowPrice");
    }

    @Test
    @DisplayName("Katman sınıf adının son ekinden belirlenir; test sınıfı olmayan dosyalar alınmaz")
    void levelComesFromClassNameSuffix() {
        assertThat(TestLevel.ofClassName("PriceAnomalyDetectorTest")).isEqualTo(TestLevel.UNIT);
        assertThat(TestLevel.ofClassName("ListingApiIT")).isEqualTo(TestLevel.INTEGRATION);
        assertThat(TestLevel.ofClassName("AdminReviewE2E")).isEqualTo(TestLevel.E2E);
        assertThat(TestLevel.ofClassName("ListingJson")).isNull();
    }

    @Test
    @DisplayName("Depodaki gerçek testler taranır: üç katman da bulunur, yardımcı sınıflar ve ajanın kendi testleri alınmaz")
    void scansTheRealTestTree() {
        TestInventory inventory = TestInventory.scan(Path.of("src", "test", "java"), EXCLUDED);

        assertThat(inventory.refs()).contains(
                "PriceAnomalyDetectorTest#classifiesPriceAgainstReference",
                "ListingApiIT#priceIsComparedWithReferencePrice",
                "AdminReviewE2E#staleAdminPageCannotOverrideADecision");
        assertThat(inventory.count(TestLevel.UNIT)).isGreaterThan(50);
        assertThat(inventory.count(TestLevel.INTEGRATION)).isGreaterThan(30);
        assertThat(inventory.count(TestLevel.E2E)).isEqualTo(14);
        assertThat(inventory.classes()).extracting(TestInventory.TestClass::name)
                .doesNotContain("E2ETestBase", "IntegrationTestBase", "ListingJson", "TestInventoryTest");
        assertThat(inventory.tests())
                .filteredOn(test -> test.ref().equals("ListingApiIT#priceIsComparedWithReferencePrice"))
                .singleElement()
                .satisfies(test -> {
                    assertThat(test.level()).isEqualTo(TestLevel.INTEGRATION);
                    assertThat(test.parameterized()).isTrue();
                    assertThat(test.displayName()).startsWith("K3: Referans fiyatın %65'i ve %135'i sınırdır");
                });
    }
}
