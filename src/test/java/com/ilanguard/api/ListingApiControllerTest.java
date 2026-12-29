package com.ilanguard.api;

import static com.ilanguard.support.TestListings.listing;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.emptyString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.regex.Matcher;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import com.ilanguard.listing.ListingNotFoundException;
import com.ilanguard.listing.ListingNotReviewableException;
import com.ilanguard.listing.ListingService;
import com.ilanguard.listing.NewListing;
import com.ilanguard.rules.Finding;
import com.ilanguard.rules.ListingStatus;

/**
 * REST API'nin HTTP sözleşmesi: durum kodları, hata gövdeleri ve girdi doğrulama (G1–G5).
 * Servis sahte nesnedir; iş kuralları ve veritabanı burada sınanmaz.
 */
@WebMvcTest(ListingApiController.class)
class ListingApiControllerTest {

    private static final String VALID = """
            {"title": "2022 Renault Clio", "licenseCode": "3400123", "brand": "Renault", "model": "Clio",
             "modelYear": 2022, "mileageKm": 60000, "price": 500000}""";

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private ListingService service;

    @Test
    @DisplayName("Geçerli ilan 201 döner; gövdede durum ve bulgular, Location başlığında ilanın adresi bulunur")
    void submitReturnsCreatedListing() throws Exception {
        when(service.submit(any())).thenReturn(listing(42, Finding.PRICE_SUSPICIOUSLY_LOW));

        postListing(VALID)
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", "/api/listings/42"))
                .andExpect(jsonPath("$.id").value(42))
                .andExpect(jsonPath("$.title").value("2022 Renault Clio"))
                .andExpect(jsonPath("$.status").value("FLAGGED"))
                .andExpect(jsonPath("$.findings", hasSize(1)))
                .andExpect(jsonPath("$.findings[0].code").value("PRICE_SUSPICIOUSLY_LOW"))
                .andExpect(jsonPath("$.findings[0].severity").value("WARNING"))
                .andExpect(jsonPath("$.findings[0].message").value(not(emptyString())))
                .andExpect(jsonPath("$.createdAt").value("2026-12-28T17:15:00Z"));

        ArgumentCaptor<NewListing> submitted = ArgumentCaptor.forClass(NewListing.class);
        verify(service).submit(submitted.capture());
        assertThat(submitted.getValue().title()).isEqualTo("2022 Renault Clio");
        assertThat(submitted.getValue().licenseCode()).isEqualTo("3400123");
        assertThat(submitted.getValue().modelYear()).isEqualTo(2022);
        assertThat(submitted.getValue().mileageKm()).isEqualTo(60_000);
        assertThat(submitted.getValue().price()).isEqualByComparingTo("500000");
    }

    @ParameterizedTest(name = "{0} = {1}")
    @MethodSource("businessRuleViolations")
    @DisplayName("İş kuralı ihlalleri biçimsel hata değildir: ilan servise ulaşır ve 201 döner")
    void businessRuleViolationsReachTheService(String field, String value) throws Exception {
        when(service.submit(any())).thenReturn(listing(7, Finding.PRICE_NOT_POSITIVE));

        postListing(with(field, value))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("REJECTED"));
    }

    static Stream<Arguments> businessRuleViolations() {
        return Stream.of(
                Arguments.of("price", "-5"),
                Arguments.of("price", "0"),
                Arguments.of("modelYear", "1800"),
                Arguments.of("modelYear", "-2022"),
                Arguments.of("mileageKm", "-1"),
                Arguments.of("licenseCode", "\"ABC\""));
    }

    @Test
    @DisplayName("G1: Boş gövdede tüm zorunlu alanlar 400 ile raporlanır ve ilan kaydedilmez")
    void missingFieldsAreReported() throws Exception {
        postListing("{}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.fields.title").exists())
                .andExpect(jsonPath("$.fields.licenseCode").exists())
                .andExpect(jsonPath("$.fields.brand").exists())
                .andExpect(jsonPath("$.fields.model").exists())
                .andExpect(jsonPath("$.fields.modelYear").exists())
                .andExpect(jsonPath("$.fields.mileageKm").exists())
                .andExpect(jsonPath("$.fields.price").exists());

        verifyNoInteractions(service);
    }

    @ParameterizedTest(name = "{0}: {2}")
    @MethodSource("invalidFields")
    @DisplayName("G1–G5: Biçimsel olarak geçersiz alan 400 döner ve ilan kaydedilmez")
    void invalidFieldIsRejected(String field, String value, String reason) throws Exception {
        postListing(with(field, value))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.fields." + field).exists());

        verifyNoInteractions(service);
    }

    static Stream<Arguments> invalidFields() {
        return Stream.of(
                Arguments.of("title", "\"   \"", "yalnızca boşluk"),
                Arguments.of("title", "null", "null"),
                Arguments.of("title", quoted("a".repeat(121)), "121 karakter"),
                Arguments.of("title", "\"a\\u0000b\"", "kontrol karakteri"),
                Arguments.of("brand", quoted("b".repeat(61)), "61 karakter"),
                Arguments.of("model", "\"\"", "boş"),
                Arguments.of("licenseCode", quoted("1".repeat(41)), "41 karakter"),
                Arguments.of("modelYear", "null", "null"),
                Arguments.of("mileageKm", "null", "null"),
                Arguments.of("price", "null", "null"),
                Arguments.of("price", "500000.999", "3 ondalık hane"),
                Arguments.of("price", "1234567890123", "13 tam hane"));
    }

    @Test
    @DisplayName("Sınır değerler kabul edilir: 120 karakter başlık, 12 tam ve 2 ondalık haneli fiyat")
    void boundaryValuesAreAccepted() throws Exception {
        when(service.submit(any())).thenReturn(listing(8));

        postListing(with("title", quoted("a".repeat(120)))).andExpect(status().isCreated());
        postListing(with("price", "999999999999.99")).andExpect(status().isCreated());
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {
            "{\"title\": ",
            "bu JSON değil",
            "[]",
            "{\"title\": \"x\", \"licenseCode\": \"3400123\", \"brand\": \"a\", \"model\": \"b\","
                    + " \"modelYear\": \"abc\", \"mileageKm\": 1, \"price\": 1}",
            "{\"title\": \"x\", \"licenseCode\": \"3400123\", \"brand\": \"a\", \"model\": \"b\","
                    + " \"modelYear\": 2022, \"mileageKm\": 99999999999, \"price\": 1}",
            "{\"title\": \"x\", \"licenseCode\": \"3400123\", \"brand\": \"a\", \"model\": \"b\","
                    + " \"modelYear\": 2022.5, \"mileageKm\": 1, \"price\": 1}",
            "{\"title\": \"x\", \"licenseCode\": \"3400123\", \"brand\": \"a\", \"model\": \"b\","
                    + " \"modelYear\": 2022, \"mileageKm\": 60000.7, \"price\": 1}",
            "{\"title\": \"x\", \"licenseCode\": \"3400123\", \"brand\": \"a\", \"model\": \"b\","
                    + " \"modelYear\": 2022, \"mileageKm\": 1, \"price\": \"ucuz\"}"
    })
    @DisplayName("Bozuk JSON ya da yanlış türde alan 400 döner")
    void malformedBodyIsRejected(String body) throws Exception {
        postListing(body)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("MALFORMED_REQUEST"));

        verifyNoInteractions(service);
    }

    @Test
    @DisplayName("Var olan ilan 200 ile döner")
    void getReturnsListing() throws Exception {
        when(service.get(42)).thenReturn(listing(42));

        mvc.perform(get("/api/listings/42"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(42))
                .andExpect(jsonPath("$.status").value("APPROVED"))
                .andExpect(jsonPath("$.findings", hasSize(0)))
                .andExpect(jsonPath("$.price").value(500000));
    }

    @Test
    @DisplayName("Olmayan ilan 404 döner")
    void unknownListingIsNotFound() throws Exception {
        when(service.get(999)).thenThrow(new ListingNotFoundException(999));

        mvc.perform(get("/api/listings/999"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("LISTING_NOT_FOUND"));
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"/api/listings/abc", "/api/listings/1.5", "/api/listings/99999999999999999999",
            "/api/listings?status=YOK"})
    @DisplayName("Geçersiz yol ya da sorgu parametresi 400 döner")
    void invalidParameterIsRejected(String path) throws Exception {
        mvc.perform(get(path))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("INVALID_PARAMETER"));
    }

    @Test
    @DisplayName("Liste, süzgeç verilmezse tüm ilanları döner")
    void listReturnsAllListings() throws Exception {
        when(service.findAll()).thenReturn(List.of(listing(2, Finding.NO_REFERENCE_PRICE), listing(1)));

        mvc.perform(get("/api/listings"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[0].id").value(2))
                .andExpect(jsonPath("$[1].id").value(1));
    }

    @Test
    @DisplayName("Liste, status parametresiyle duruma göre süzülür")
    void listFiltersByStatus() throws Exception {
        when(service.findByStatus(ListingStatus.FLAGGED)).thenReturn(List.of(listing(2, Finding.NO_REFERENCE_PRICE)));

        mvc.perform(get("/api/listings").param("status", "FLAGGED"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].status").value("FLAGGED"));
    }

    @Test
    @DisplayName("A1: Onay isteği güncel ilanı 200 ile döner")
    void approveReturnsUpdatedListing() throws Exception {
        when(service.approve(42)).thenReturn(listing(42));

        mvc.perform(post("/api/listings/42/approve"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("APPROVED"));
    }

    @Test
    @DisplayName("A1: Ret isteği güncel ilanı 200 ile döner")
    void rejectReturnsUpdatedListing() throws Exception {
        when(service.reject(42)).thenReturn(listing(42, Finding.LICENSE_NOT_ACTIVE));

        mvc.perform(post("/api/listings/42/reject"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REJECTED"));
    }

    @Test
    @DisplayName("A2: Onay beklemeyen ilan için karar isteği 409 döner")
    void decisionOnNonFlaggedListingIsConflict() throws Exception {
        when(service.approve(42)).thenThrow(new ListingNotReviewableException(42L, ListingStatus.APPROVED));

        mvc.perform(post("/api/listings/42/approve"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("LISTING_NOT_REVIEWABLE"));
    }

    @Test
    @DisplayName("Olmayan ilan için karar isteği 404 döner")
    void decisionOnUnknownListingIsNotFound() throws Exception {
        when(service.reject(999)).thenThrow(new ListingNotFoundException(999));

        mvc.perform(post("/api/listings/999/reject"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("LISTING_NOT_FOUND"));
    }

    private ResultActions postListing(String body) throws Exception {
        return mvc.perform(post("/api/listings").contentType(MediaType.APPLICATION_JSON).content(body));
    }

    /** Geçerli gövdedeki bir alanın değerini, verilen ham JSON değeriyle değiştirir. */
    private static String with(String field, String rawJsonValue) {
        return VALID.replaceAll(
                "\"" + field + "\": [^,}]+",
                Matcher.quoteReplacement("\"" + field + "\": " + rawJsonValue));
    }

    private static String quoted(String value) {
        return "\"" + value + "\"";
    }
}
