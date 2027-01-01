package com.ilanguard.api;

import static com.ilanguard.support.ListingJson.ACTIVE_LICENSE;
import static com.ilanguard.support.ListingJson.SUSPENDED_LICENSE;
import static com.ilanguard.support.ListingJson.clio;
import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import com.ilanguard.listing.ListingRepository;
import com.ilanguard.rules.Finding;
import com.ilanguard.support.ApiReply;
import com.ilanguard.support.IntegrationTestBase;
import com.ilanguard.support.ListingJson;

/**
 * REST API, uçtan uca: gerçek HTTP isteği → denetleyici → servis → kurallar → PostgreSQL.
 * Birim testlerinden farkı hiçbir parçanın sahte olmamasıdır; kural kimlikleri docs/gereksinimler.md içindedir.
 */
class ListingApiIT extends IntegrationTestBase {

    @Autowired
    private ListingRepository listings;

    @Autowired
    private JdbcTemplate jdbc;

    // ---------------------------------------------------------------- İlan gönderme: K1–K3, D1–D3

    @Test
    @DisplayName("D3: Kurallardan geçen ilan 201 ile kaydedilir ve Location adresinden aynen okunur")
    void cleanListingIsCreatedAndCanBeFetched() {
        ApiReply created = submitListing(clio().with("title", "Temiz Clio"));

        assertThat(created.status()).isEqualTo(201);
        assertThat(created.listingStatus()).isEqualTo("APPROVED");
        assertThat(created.findingCodes()).isEmpty();
        assertThat(created.text("$.createdAt")).isNotBlank();
        assertThat(created.<Object>read("$.reviewedAt")).isNull();
        assertThat(created.header("Location")).isEqualTo("/api/listings/" + created.id());

        ApiReply fetched = ApiReply.of(get(created.header("Location")));

        assertThat(fetched.status()).isEqualTo(200);
        assertThat(fetched.id()).isEqualTo(created.id());
        assertThat(fetched.text("$.title")).isEqualTo("Temiz Clio");
        assertThat(fetched.text("$.brand")).isEqualTo("Renault");
        assertThat(fetched.text("$.model")).isEqualTo("Clio");
        assertThat(fetched.<Integer>read("$.modelYear")).isEqualTo(2022);
        assertThat(fetched.<Integer>read("$.mileageKm")).isEqualTo(60_000);
        assertThat(fetched.text("$.licenseCode")).isEqualTo(ACTIVE_LICENSE);
        assertThat(fetched.listingStatus()).isEqualTo("APPROVED");
        assertThat(fetched.text("$.createdAt")).isEqualTo(created.text("$.createdAt"));
        // Fiyat, kayıt anında da veritabanından okunduğunda da kuruş hassasiyetinde döner.
        assertThat(created.body()).contains("\"price\":1060000.00");
        assertThat(fetched.body()).contains("\"price\":1060000.00");
    }

    @ParameterizedTest(name = "{0} TL → {1} {2}")
    @CsvSource(textBlock = """
            500000,     FLAGGED,  PRICE_SUSPICIOUSLY_LOW
            688999.99,  FLAGGED,  PRICE_SUSPICIOUSLY_LOW
            689000,     APPROVED,
            1060000,    APPROVED,
            1431000,    APPROVED,
            1431000.01, FLAGGED,  PRICE_SUSPICIOUSLY_HIGH
            2500000,    FLAGGED,  PRICE_SUSPICIOUSLY_HIGH
            """)
    @DisplayName("K3: Referans fiyatın %65'i ve %135'i sınırdır; sınırın kendisi normal, bir kuruş ötesi şüphelidir")
    void priceIsComparedWithReferencePrice(BigDecimal price, String expectedStatus, String expectedFinding) {
        ApiReply created = submitListing(clio().with("price", price));

        assertThat(created.status()).isEqualTo(201);
        assertThat(created.listingStatus()).isEqualTo(expectedStatus);
        assertThat(created.findingCodes()).isEqualTo(expectedFinding == null ? List.of() : List.of(expectedFinding));
    }

    @Test
    @DisplayName("K3.2: Şüpheli ilanın bulgusu kodu, düzeyi ve açıklamasıyla döner")
    void findingCarriesSeverityAndMessage() {
        ApiReply created = submitListing(clio().with("price", 500_000));

        assertThat(created.<Integer>read("$.findings.length()")).isEqualTo(1);
        assertThat(created.text("$.findings[0].code")).isEqualTo("PRICE_SUSPICIOUSLY_LOW");
        assertThat(created.text("$.findings[0].severity")).isEqualTo("WARNING");
        assertThat(created.text("$.findings[0].message")).isEqualTo(Finding.PRICE_SUSPICIOUSLY_LOW.message());
    }

    @Test
    @DisplayName("K3.1: Referans fiyatı olmayan araç incelemeye düşer")
    void vehicleWithoutReferencePriceIsFlagged() {
        ApiReply created = submitListing(clio().with("brand", "Tofaş").with("model", "Şahin"));

        assertThat(created.listingStatus()).isEqualTo("FLAGGED");
        assertThat(created.findingCodes()).containsExactly("NO_REFERENCE_PRICE");
    }

    @Test
    @DisplayName("K3.1: Referans fiyat aranırken marka ve modelde büyük/küçük harf ayrımı yapılmaz")
    void referencePriceLookupIgnoresCase() {
        ApiReply created = submitListing(clio().with("brand", "RENAULT").with("model", "clio"));

        assertThat(created.listingStatus()).isEqualTo("APPROVED");
    }

    @ParameterizedTest(name = "\"{0}\" → {1}")
    @CsvSource(textBlock = """
            0100321,  LICENSE_NOT_ACTIVE
            6100654,  LICENSE_NOT_ACTIVE
            0600999,  LICENSE_NOT_FOUND
            8200123,  LICENSE_INVALID_FORMAT
            0000123,  LICENSE_INVALID_FORMAT
            340012,   LICENSE_INVALID_FORMAT
            34A0123,  LICENSE_INVALID_FORMAT
            """)
    @DisplayName("K1: Geçersiz, kayıtsız ya da aktif olmayan yetki belgesi ilanı reddettirir")
    void licenseProblemsRejectTheListing(String licenseCode, String expectedFinding) {
        ApiReply created = submitListing(clio().with("licenseCode", licenseCode));

        assertThat(created.status()).isEqualTo(201);
        assertThat(created.listingStatus()).isEqualTo("REJECTED");
        assertThat(created.findingCodes()).containsExactly(expectedFinding);
        assertThat(created.text("$.findings[0].severity")).isEqualTo("ERROR");
    }

    @Test
    @DisplayName("K1.1: Yetki belgesi kodunun başındaki ve sonundaki boşluklar yok sayılır")
    void licenseCodeIsTrimmedBeforeLookup() {
        ApiReply created = submitListing(clio().with("licenseCode", "  3400123 "));

        assertThat(created.listingStatus()).isEqualTo("APPROVED");
    }

    @ParameterizedTest(name = "{0} model, {1} km → {2}")
    @CsvSource(textBlock = """
            2022, 400000, MILEAGE_TOO_HIGH_FOR_AGE
            2020, 1000,   MILEAGE_TOO_LOW_FOR_AGE
            """)
    @DisplayName("K2.4–K2.5: Araç yaşına göre olağandışı kilometre ilanı incelemeye düşürür")
    void unusualMileageIsFlagged(int modelYear, int mileageKm, String expectedFinding) {
        // Fiyat, o model yılının referans fiyatıdır; tek bulgu kilometre uyarısı olmalıdır.
        int referencePrice = modelYear == 2022 ? 1_060_000 : 900_000;

        ApiReply created = submitListing(clio()
                .with("modelYear", modelYear).with("mileageKm", mileageKm).with("price", referencePrice));

        assertThat(created.listingStatus()).isEqualTo("FLAGGED");
        assertThat(created.findingCodes()).containsExactly(expectedFinding);
    }

    @Test
    @DisplayName("D1: Birden çok kural ihlal edilirse bulguların hepsi toplanır; reddedilen ilan da saklanır")
    void allViolationsAreCollectedAndStored() {
        ApiReply created = submitListing(clio()
                .with("licenseCode", SUSPENDED_LICENSE)
                .with("price", -5)
                .with("modelYear", 1900)
                .with("mileageKm", -1));

        assertThat(created.status()).isEqualTo(201);
        assertThat(created.listingStatus()).isEqualTo("REJECTED");
        assertThat(created.findingCodes()).containsExactlyInAnyOrder(
                "LICENSE_NOT_ACTIVE", "PRICE_NOT_POSITIVE", "MODEL_YEAR_OUT_OF_RANGE", "MILEAGE_NEGATIVE");

        ApiReply fetched = ApiReply.of(get("/api/listings/" + created.id()));
        assertThat(fetched.listingStatus()).isEqualTo("REJECTED");
        assertThat(fetched.findingCodes()).isEqualTo(created.findingCodes());

        // Bulgular veritabanında ilanla ilişkili satırlar olarak durur.
        List<String> stored = jdbc.queryForList(
                "select finding from listing_finding where listing_id = ? order by finding", String.class, created.id());
        assertThat(stored).containsExactly(
                "LICENSE_NOT_ACTIVE", "MILEAGE_NEGATIVE", "MODEL_YEAR_OUT_OF_RANGE", "PRICE_NOT_POSITIVE");
    }

    @Test
    @DisplayName("Türkçe karakterler ve kesme işareti bozulmadan saklanır")
    void turkishCharactersSurviveTheRoundTrip() {
        String title = "Şoförün İlk Çığlığı: Ömer'in öğütülmüş güğümü";

        ApiReply created = submitListing(clio().with("title", title));

        assertThat(created.text("$.title")).isEqualTo(title);
        assertThat(ApiReply.of(get("/api/listings/" + created.id())).text("$.title")).isEqualTo(title);
    }

    @Test
    @DisplayName("İstemci durumu, kimliği ya da bulguları kendisi belirleyemez; fazladan alanlar yok sayılır")
    void clientCannotSetStatusOrId() {
        ApiReply created = submitListing(clio()
                .with("licenseCode", SUSPENDED_LICENSE)
                .with("id", 987_654_321)
                .with("status", "APPROVED")
                .with("findings", List.of())
                .with("reviewedAt", "2020-01-01T00:00:00Z"));

        assertThat(created.status()).isEqualTo(201);
        assertThat(created.id()).isNotEqualTo(987_654_321L);
        assertThat(created.listingStatus()).isEqualTo("REJECTED");
        assertThat(created.findingCodes()).containsExactly("LICENSE_NOT_ACTIVE");
        assertThat(created.<Object>read("$.reviewedAt")).isNull();
    }

    // ---------------------------------------------------------------- Girdi doğrulama: G1–G5

    @ParameterizedTest(name = "{0} eksik")
    @ValueSource(strings = {"title", "licenseCode", "brand", "model", "modelYear", "mileageKm", "price"})
    @DisplayName("G1: Zorunlu alan eksikse 400 döner, alan adı raporlanır ve ilan kaydedilmez")
    void missingFieldIsRejectedAndNothingIsStored(String field) {
        long before = listings.count();

        ApiReply missing = submitListing(clio().without(field));
        ApiReply explicitNull = submitListing(clio().with(field, null));

        for (ApiReply reply : List.of(missing, explicitNull)) {
            assertThat(reply.status()).isEqualTo(400);
            assertThat(reply.error()).isEqualTo("VALIDATION_FAILED");
            assertThat(reply.text("$.fields." + field)).isNotBlank();
        }
        assertThat(listings.count()).isEqualTo(before);
    }

    @ParameterizedTest(name = "{0} yalnızca boşluk")
    @ValueSource(strings = {"title", "licenseCode", "brand", "model"})
    @DisplayName("G1: Metin alanı yalnızca boşluktan oluşamaz")
    void blankTextFieldIsRejected(String field) {
        long before = listings.count();

        ApiReply reply = submitListing(clio().with(field, "   "));

        assertThat(reply.status()).isEqualTo(400);
        assertThat(reply.error()).isEqualTo("VALIDATION_FAILED");
        assertThat(reply.text("$.fields." + field)).isNotBlank();
        assertThat(listings.count()).isEqualTo(before);
    }

    @ParameterizedTest(name = "{0}: en çok {1} karakter")
    @CsvSource({"title, 120", "brand, 60", "model, 60", "licenseCode, 40"})
    @DisplayName("G2: En uzun geçerli metin veritabanına sığar; bir karakter fazlası 400 döner")
    void textLengthLimitsMatchTheDatabaseColumns(String field, int maxLength) {
        ApiReply atLimit = submitListing(clio().with(field, "7".repeat(maxLength)));
        ApiReply overLimit = submitListing(clio().with(field, "7".repeat(maxLength + 1)));

        assertThat(atLimit.status()).isEqualTo(201);
        assertThat(ApiReply.of(get("/api/listings/" + atLimit.id())).text("$." + field)).hasSize(maxLength);
        assertThat(overLimit.status()).isEqualTo(400);
        assertThat(overLimit.text("$.fields." + field)).isNotBlank();
    }

    @Test
    @DisplayName("G4: En büyük geçerli fiyat veritabanına sığar; fazla tam ya da ondalık hane 400 döner")
    void priceDigitLimitsMatchTheDatabaseColumn() {
        ApiReply largest = submitListing(clio().with("price", new BigDecimal("999999999999.99")));
        ApiReply tooManyIntegerDigits = submitListing(clio().with("price", new BigDecimal("1000000000000")));
        ApiReply tooManyFractionDigits = submitListing(clio().with("price", new BigDecimal("1060000.001")));

        assertThat(largest.status()).isEqualTo(201);
        assertThat(ApiReply.of(get("/api/listings/" + largest.id())).body()).contains("\"price\":999999999999.99");
        assertThat(tooManyIntegerDigits.status()).isEqualTo(400);
        assertThat(tooManyIntegerDigits.text("$.fields.price")).isNotBlank();
        assertThat(tooManyFractionDigits.status()).isEqualTo(400);
        assertThat(tooManyFractionDigits.text("$.fields.price")).isNotBlank();
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("nonIntegerNumbers")
    @DisplayName("G3: Model yılı ve kilometre tam sayı olmalıdır; kesirli değer yuvarlanmaz, 400 döner")
    void fractionalYearOrMileageIsRejected(String description, String body) {
        long before = listings.count();

        ApiReply reply = ApiReply.of(postJson("/api/listings", body));

        assertThat(reply.status()).isEqualTo(400);
        assertThat(reply.error()).isEqualTo("MALFORMED_REQUEST");
        assertThat(listings.count()).isEqualTo(before);
    }

    static Stream<Arguments> nonIntegerNumbers() {
        return Stream.of(
                Arguments.of("model yılı 2022.5", rawListing("\"modelYear\": 2022.5, \"mileageKm\": 60000")),
                Arguments.of("kilometre 60000.7", rawListing("\"modelYear\": 2022, \"mileageKm\": 60000.7")),
                Arguments.of("model yılı metin", rawListing("\"modelYear\": \"yeni\", \"mileageKm\": 60000")),
                Arguments.of("kilometre int sınırını aşıyor",
                        rawListing("\"modelYear\": 2022, \"mileageKm\": 99999999999")));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("numbersWrittenAsText")
    @DisplayName("G3–G4: Sayı olarak okunabilen metin sayı kabul edilir ve ilan kaydedilir")
    void numericTextIsAcceptedAsNumber(String description, String body) {
        ApiReply reply = ApiReply.of(postJson("/api/listings", body));

        assertThat(reply.status()).isEqualTo(201);
        assertThat(reply.<Integer>read("$.modelYear")).isEqualTo(2022);
        assertThat(reply.<Integer>read("$.mileageKm")).isEqualTo(60_000);
        assertThat(reply.listingStatus()).isEqualTo("APPROVED");
    }

    static Stream<Arguments> numbersWrittenAsText() {
        return Stream.of(
                Arguments.of("model yılı \"2022\"", rawListing("\"modelYear\": \"2022\", \"mileageKm\": 60000")),
                Arguments.of("kilometre \"60000\"", rawListing("\"modelYear\": 2022, \"mileageKm\": \"60000\"")),
                Arguments.of("fiyat \"1060000\"",
                        rawListing("\"modelYear\": 2022, \"mileageKm\": 60000, \"price\": \"1060000\"")));
    }

    @ParameterizedTest(name = "fiyat = {0}")
    @ValueSource(strings = {"\"ucuz\"", "true"})
    @DisplayName("G4: Sayıya çevrilemeyen fiyat 400 MALFORMED_REQUEST döner ve ilan kaydedilmez")
    void priceThatIsNotANumberIsRejected(String price) {
        long before = listings.count();

        ApiReply reply = ApiReply.of(postJson("/api/listings",
                rawListing("\"modelYear\": 2022, \"mileageKm\": 60000, \"price\": " + price)));

        assertThat(reply.status()).isEqualTo(400);
        assertThat(reply.error()).isEqualTo("MALFORMED_REQUEST");
        assertThat(listings.count()).isEqualTo(before);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("controlCharacters")
    @DisplayName("G5: Kontrol karakteri içeren metin 400 döner")
    void controlCharactersAreRejected(String description, String title) {
        ApiReply reply = submitListing(clio().with("title", title));

        assertThat(reply.status()).isEqualTo(400);
        assertThat(reply.text("$.fields.title")).isNotBlank();
    }

    static Stream<Arguments> controlCharacters() {
        return Stream.of(
                Arguments.of("NUL (PostgreSQL metin alanında saklayamaz)", "Clio\u0000"),
                Arguments.of("satır sonu", "Clio\nikinci satır"),
                Arguments.of("sekme", "Clio\tTurbo"),
                Arguments.of("ESC", "Clio\u001b[31m"));
    }

    // ---------------------------------------------------------------- Sağlamlık: R1

    @ParameterizedTest(name = "{0} → {2}")
    @MethodSource("hostileBodies")
    @DisplayName("R1: Bozuk ya da kötü niyetli gövdeler 5xx üretmez")
    void hostileBodiesNeverCauseServerErrors(String description, String body, int expectedStatus) {
        HttpResponse<String> response = postJson("/api/listings", body);

        assertThat(response.statusCode()).isEqualTo(expectedStatus);
    }

    static Stream<Arguments> hostileBodies() {
        return Stream.of(
                Arguments.of("boş gövde", "", 400),
                Arguments.of("boş nesne", "{}", 400),
                Arguments.of("dizi", "[]", 400),
                Arguments.of("yalnızca null", "null", 400),
                Arguments.of("yalnızca metin", "\"ilan\"", 400),
                Arguments.of("kapanmamış JSON", "{\"title\": \"Clio\"", 400),
                Arguments.of("başlık yerine dizi", clio().with("title", List.of("a", "b")).toJson(), 400),
                Arguments.of("fiyat 1e400", rawListing("\"modelYear\": 2022, \"mileageKm\": 1, \"price\": 1e400"), 400),
                Arguments.of("fiyat 1e-400", rawListing("\"modelYear\": 2022, \"mileageKm\": 1, \"price\": 1e-400"), 400),
                Arguments.of("fiyat NaN", rawListing("\"modelYear\": 2022, \"mileageKm\": 1, \"price\": NaN"), 400),
                Arguments.of("5.000 düzey iç içe dizi", "[".repeat(5_000), 400),
                Arguments.of("200.000 karakterlik başlık", clio().with("title", "a".repeat(200_000)).toJson(), 400),
                Arguments.of("int sınır değerleri",
                        clio().with("modelYear", Integer.MIN_VALUE).with("mileageKm", Integer.MAX_VALUE).toJson(), 201),
                Arguments.of("ters int sınır değerleri",
                        clio().with("modelYear", Integer.MAX_VALUE).with("mileageKm", Integer.MIN_VALUE).toJson(), 201),
                Arguments.of("sıfır fiyat", clio().with("price", 0).toJson(), 201),
                Arguments.of("emoji", clio().with("title", "🚗 Clio 🔥").toJson(), 201));
    }

    @Test
    @DisplayName("R1/W1: SQL ve HTML içeren başlık düz metin olarak saklanır; tablo yerinde durur")
    void sqlAndHtmlInTitleAreStoredAsPlainText() {
        String title = "Robert'); DROP TABLE listing;-- <script>alert(1)</script>";

        ApiReply created = submitListing(clio().with("title", title));

        assertThat(created.status()).isEqualTo(201);
        assertThat(ApiReply.of(get("/api/listings/" + created.id())).text("$.title")).isEqualTo(title);
        assertThat(jdbc.queryForObject("select title from listing where id = ?", String.class, created.id()))
                .isEqualTo(title);
    }

    @Test
    @DisplayName("R1: JSON olmayan içerik türü 415, desteklenmeyen yöntem 405 döner")
    void unsupportedMediaTypeAndMethodAreClientErrors() {
        HttpResponse<String> plainText = send(request("/api/listings")
                .header("Content-Type", "text/plain")
                .POST(HttpRequest.BodyPublishers.ofString(clio().toJson())));
        HttpResponse<String> delete = send(request("/api/listings/1").DELETE());
        HttpResponse<String> put = send(request("/api/listings/1")
                .header("Content-Type", "application/json")
                .PUT(HttpRequest.BodyPublishers.ofString(clio().toJson())));

        assertThat(plainText.statusCode()).isEqualTo(415);
        assertThat(delete.statusCode()).isEqualTo(405);
        assertThat(put.statusCode()).isEqualTo(405);
    }

    // ---------------------------------------------------------------- Sorgulama

    @Test
    @DisplayName("Olmayan ilan 404, sayı olmayan kimlik ve bilinmeyen durum 400 döner")
    void unknownListingAndInvalidParameters() {
        ApiReply unknown = ApiReply.of(get("/api/listings/" + Long.MAX_VALUE));
        ApiReply notANumber = ApiReply.of(get("/api/listings/abc"));
        ApiReply unknownStatus = ApiReply.of(get("/api/listings?status=YOK"));

        assertThat(unknown.status()).isEqualTo(404);
        assertThat(unknown.error()).isEqualTo("LISTING_NOT_FOUND");
        assertThat(notANumber.status()).isEqualTo(400);
        assertThat(notANumber.error()).isEqualTo("INVALID_PARAMETER");
        assertThat(unknownStatus.status()).isEqualTo(400);
        assertThat(unknownStatus.error()).isEqualTo("INVALID_PARAMETER");
    }

    @Test
    @DisplayName("Liste yeniden eskiye sıralıdır")
    void listIsOrderedNewestFirst() {
        long older = submitListing(clio()).id();
        long newer = submitListing(clio()).id();

        ApiReply all = ApiReply.of(get("/api/listings"));

        assertThat(all.status()).isEqualTo(200);
        assertThat(all.ids()).contains(older, newer);
        assertThat(all.ids().indexOf(newer)).isLessThan(all.ids().indexOf(older));
    }

    @ParameterizedTest(name = "status={0}")
    @ValueSource(strings = {"APPROVED", "FLAGGED", "REJECTED"})
    @DisplayName("Liste status parametresiyle süzülür: yalnızca o durumdaki ilanlar döner")
    void listIsFilteredByStatus(String status) {
        long approved = submitListing(clio()).id();
        long flagged = submitListing(clio().with("price", 500_000)).id();
        long rejected = submitListing(clio().with("licenseCode", SUSPENDED_LICENSE)).id();
        long expected = switch (status) {
            case "APPROVED" -> approved;
            case "FLAGGED" -> flagged;
            default -> rejected;
        };

        ApiReply filtered = ApiReply.of(get("/api/listings?status=" + status));

        assertThat(filtered.status()).isEqualTo(200);
        assertThat(filtered.<List<String>>read("$[*].status")).isNotEmpty().containsOnly(status);
        assertThat(filtered.ids()).contains(expected);
        assertThat(filtered.ids().stream().filter(List.of(approved, flagged, rejected)::contains))
                .containsExactly(expected);
    }

    // ---------------------------------------------------------------- Admin kararı: A1–A3

    @Test
    @DisplayName("A1/A3: Şüpheli ilan onaylanır; karar kalıcıdır, karar zamanı kaydedilir, bulgular silinmez")
    void flaggedListingCanBeApproved() {
        long id = submitListing(clio().with("price", 500_000)).id();

        ApiReply approved = ApiReply.of(post("/api/listings/" + id + "/approve"));

        assertThat(approved.status()).isEqualTo(200);
        assertThat(approved.listingStatus()).isEqualTo("APPROVED");
        assertThat(approved.text("$.reviewedAt")).isNotBlank();
        assertThat(approved.findingCodes()).containsExactly("PRICE_SUSPICIOUSLY_LOW");

        ApiReply fetched = ApiReply.of(get("/api/listings/" + id));
        assertThat(fetched.listingStatus()).isEqualTo("APPROVED");
        assertThat(fetched.text("$.reviewedAt")).isEqualTo(approved.text("$.reviewedAt"));
        assertThat(fetched.findingCodes()).containsExactly("PRICE_SUSPICIOUSLY_LOW");
        assertThat(ApiReply.of(get("/api/listings?status=FLAGGED")).ids()).doesNotContain(id);
    }

    @Test
    @DisplayName("A1: Şüpheli ilan reddedilir ve karar kalıcıdır")
    void flaggedListingCanBeRejected() {
        long id = submitListing(clio().with("price", 2_500_000)).id();

        ApiReply rejected = ApiReply.of(post("/api/listings/" + id + "/reject"));

        assertThat(rejected.status()).isEqualTo(200);
        assertThat(rejected.listingStatus()).isEqualTo("REJECTED");
        assertThat(rejected.text("$.reviewedAt")).isNotBlank();
        assertThat(ApiReply.of(get("/api/listings/" + id)).listingStatus()).isEqualTo("REJECTED");
    }

    @ParameterizedTest(name = "önce {0}, sonra {1}")
    @CsvSource({"approve, approve", "approve, reject", "reject, approve", "reject, reject"})
    @DisplayName("A2: Karar verilmiş ilan için ikinci karar 409 döner ve durum değişmez")
    void secondDecisionIsConflict(String first, String second) {
        long id = submitListing(clio().with("price", 500_000)).id();
        ApiReply firstDecision = ApiReply.of(post("/api/listings/" + id + "/" + first));

        ApiReply secondDecision = ApiReply.of(post("/api/listings/" + id + "/" + second));

        assertThat(secondDecision.status()).isEqualTo(409);
        assertThat(secondDecision.error()).isEqualTo("LISTING_NOT_REVIEWABLE");
        ApiReply fetched = ApiReply.of(get("/api/listings/" + id));
        assertThat(fetched.listingStatus()).isEqualTo(firstDecision.listingStatus());
        assertThat(fetched.text("$.reviewedAt")).isEqualTo(firstDecision.text("$.reviewedAt"));
    }

    @Test
    @DisplayName("A2: Kendiliğinden onaylanan ya da reddedilen ilan için karar verilemez")
    void automaticallyDecidedListingsAreNotReviewable() {
        long approved = submitListing(clio()).id();
        long rejected = submitListing(clio().with("licenseCode", SUSPENDED_LICENSE)).id();

        assertThat(post("/api/listings/" + approved + "/reject").statusCode()).isEqualTo(409);
        assertThat(post("/api/listings/" + rejected + "/approve").statusCode()).isEqualTo(409);
        assertThat(ApiReply.of(get("/api/listings/" + approved)).listingStatus()).isEqualTo("APPROVED");
        assertThat(ApiReply.of(get("/api/listings/" + rejected)).listingStatus()).isEqualTo("REJECTED");
    }

    @Test
    @DisplayName("Olmayan ilan için karar 404, sayı olmayan kimlik 400 döner")
    void decisionOnUnknownListing() {
        ApiReply unknown = ApiReply.of(post("/api/listings/" + Long.MAX_VALUE + "/approve"));
        ApiReply notANumber = ApiReply.of(post("/api/listings/abc/reject"));

        assertThat(unknown.status()).isEqualTo(404);
        assertThat(unknown.error()).isEqualTo("LISTING_NOT_FOUND");
        assertThat(notANumber.status()).isEqualTo(400);
        assertThat(notANumber.error()).isEqualTo("INVALID_PARAMETER");
    }

    // ---------------------------------------------------------------- Referans fiyatlar

    @Test
    @DisplayName("Referans fiyatlar marka, model ve model yılına göre sıralı döner")
    void referencePricesAreListedInOrder() {
        ApiReply reply = ApiReply.of(get("/api/reference-prices"));

        assertThat(reply.status()).isEqualTo(200);
        assertThat(reply.<Integer>read("$.length()")).isEqualTo(24);
        assertThat(reply.<List<String>>read("$[*].brand")).isSorted()
                .containsOnly("Fiat", "Renault", "Toyota", "Volkswagen");
        assertThat(reply.text("$[0].brand")).isEqualTo("Fiat");
        assertThat(reply.<Integer>read("$[0].modelYear")).isEqualTo(2020);
        assertThat(reply.<List<Number>>read(
                "$[?(@.brand == 'Renault' && @.model == 'Clio' && @.modelYear == 2022)].averagePrice"))
                .singleElement()
                .satisfies(price -> assertThat(price.intValue()).isEqualTo(ListingJson.CLIO_2022_REFERENCE_PRICE));
    }

    /** Sayı alanları olduğu gibi (ham JSON olarak) verilen, diğer alanları geçerli bir ilan gövdesi. */
    private static String rawListing(String numericFields) {
        String price = numericFields.contains("\"price\"") ? "" : ", \"price\": 1060000";
        return "{\"title\": \"2022 Renault Clio\", \"licenseCode\": \"3400123\", \"brand\": \"Renault\","
                + " \"model\": \"Clio\", " + numericFields + price + "}";
    }
}
