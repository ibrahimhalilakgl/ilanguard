package com.ilanguard.web;

import static com.ilanguard.support.TestListings.listing;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.ilanguard.listing.ListingNotFoundException;
import com.ilanguard.listing.ListingService;
import com.ilanguard.listing.NewListing;
import com.ilanguard.reference.ReferencePriceRepository;
import com.ilanguard.rules.Finding;
import com.ilanguard.rules.ListingStatus;

/**
 * İlan sayfaları: liste, form ve ayrıntı. Şablonlar gerçekten işlenir; servis sahte nesnedir.
 */
@WebMvcTest(ListingController.class)
@Import(ViewFormat.class)
class ListingControllerTest {

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private ListingService service;

    @MockitoBean
    private ReferencePriceRepository referencePrices;

    @BeforeEach
    void suggestions() {
        when(referencePrices.findDistinctBrands()).thenReturn(List.of("Fiat", "Renault"));
        when(referencePrices.findDistinctModels()).thenReturn(List.of("Clio", "Egea"));
    }

    @Test
    @DisplayName("İlan listesi yalnızca onaylı ilanları, Türkçe biçimlenmiş fiyat ve kilometreyle gösterir")
    void listShowsApprovedListings() throws Exception {
        when(service.findByStatus(ListingStatus.APPROVED)).thenReturn(List.of(listing(42)));

        mvc.perform(get("/listings"))
                .andExpect(status().isOk())
                .andExpect(view().name("listings/list"))
                .andExpect(content().string(containsString("2022 Renault Clio")))
                .andExpect(content().string(containsString("500.000 TL")))
                .andExpect(content().string(containsString("60.000 km")))
                .andExpect(content().string(containsString("href=\"/listings/42\"")));

        verify(service).findByStatus(ListingStatus.APPROVED);
    }

    @Test
    @DisplayName("Yayında ilan yoksa liste bunu söyler")
    void emptyListIsExplained() throws Exception {
        when(service.findByStatus(ListingStatus.APPROVED)).thenReturn(List.of());

        mvc.perform(get("/listings"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Henüz yayında ilan yok.")));
    }

    @Test
    @DisplayName("İlan formu marka ve model önerileriyle açılır")
    void formIsShownWithSuggestions() throws Exception {
        mvc.perform(get("/listings/new"))
                .andExpect(status().isOk())
                .andExpect(view().name("listings/form"))
                .andExpect(content().string(containsString("id=\"listing-form\"")))
                .andExpect(content().string(containsString("<option value=\"Renault\">")))
                .andExpect(content().string(containsString("<option value=\"Egea\">")));
    }

    @Test
    @DisplayName("Geçerli form ilanı gönderir ve sonuç sayfasına yönlendirir")
    void validFormRedirectsToResult() throws Exception {
        when(service.submit(any())).thenReturn(listing(42, Finding.PRICE_SUSPICIOUSLY_LOW));

        mvc.perform(form("2022", "500000"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/listings/42"))
                .andExpect(flash().attributeExists("message"));

        verify(service).submit(any());
    }

    @Test
    @DisplayName("G1: Boş form hata mesajlarıyla yeniden gösterilir ve ilan kaydedilmez")
    void emptyFormIsRedisplayedWithErrors() throws Exception {
        mvc.perform(post("/listings"))
                .andExpect(status().isOk())
                .andExpect(view().name("listings/form"))
                .andExpect(model().attributeHasFieldErrors("listingRequest",
                        "title", "licenseCode", "brand", "model", "modelYear", "mileageKm", "price"))
                .andExpect(content().string(containsString("id=\"form-errors\"")))
                .andExpect(content().string(containsString("Başlık boş olamaz")))
                .andExpect(content().string(containsString("Fiyat boş olamaz")));

        verifyNoInteractions(service);
    }

    @Test
    @DisplayName("G3: Sayı alanına sayı olmayan değer girilirse anlaşılır mesaj gösterilir ve girilen değer korunur")
    void nonNumericValueIsExplained() throws Exception {
        mvc.perform(form("iki bin", "500000"))
                .andExpect(status().isOk())
                .andExpect(view().name("listings/form"))
                .andExpect(model().attributeHasFieldErrors("listingRequest", "modelYear"))
                .andExpect(content().string(containsString("Geçerli bir tam sayı girin")))
                .andExpect(content().string(containsString("value=\"2022 Renault Clio\"")));

        verifyNoInteractions(service);
    }

    @Test
    @DisplayName("Negatif fiyat formda hata değildir; ilan gönderilir ve kurallar karar verir")
    void negativePriceIsLeftToTheRules() throws Exception {
        when(service.submit(any())).thenReturn(listing(7, Finding.PRICE_NOT_POSITIVE));

        mvc.perform(form("2022", "-5"))
                .andExpect(redirectedUrl("/listings/7"));

        ArgumentCaptor<NewListing> submitted = ArgumentCaptor.forClass(NewListing.class);
        verify(service).submit(submitted.capture());
        assertThat(submitted.getValue().price()).isEqualByComparingTo("-5");
    }

    @Test
    @DisplayName("Ayrıntı sayfası ilanın durumunu ve bulgularını gösterir")
    void detailShowsStatusAndFindings() throws Exception {
        when(service.get(42)).thenReturn(
                listing(42, Finding.PRICE_SUSPICIOUSLY_LOW, Finding.MILEAGE_TOO_HIGH_FOR_AGE));

        mvc.perform(get("/listings/42"))
                .andExpect(status().isOk())
                .andExpect(view().name("listings/detail"))
                .andExpect(content().string(containsString("data-status=\"FLAGGED\"")))
                .andExpect(content().string(containsString("Admin onayı bekliyor")))
                .andExpect(content().string(containsString("data-finding=\"PRICE_SUSPICIOUSLY_LOW\"")))
                .andExpect(content().string(containsString("data-finding=\"MILEAGE_TOO_HIGH_FOR_AGE\"")))
                .andExpect(content().string(containsString(Finding.MILEAGE_TOO_HIGH_FOR_AGE.message())))
                .andExpect(content().string(containsString("28.12.2026 20:15")));
    }

    @Test
    @DisplayName("Bulgusu olmayan ilanın ayrıntı sayfası kurallardan geçtiğini söyler")
    void detailOfCleanListing() throws Exception {
        when(service.get(42)).thenReturn(listing(42));

        mvc.perform(get("/listings/42"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("data-status=\"APPROVED\"")))
                .andExpect(content().string(containsString("id=\"no-findings\"")));
    }

    @Test
    @DisplayName("Başlıktaki HTML kaçışlanır; betik çalıştırılamaz")
    void titleIsEscaped() throws Exception {
        when(service.get(42)).thenReturn(listing(42, "<script>alert(1)</script>"));

        mvc.perform(get("/listings/42"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("&lt;script&gt;alert(1)&lt;/script&gt;")))
                .andExpect(content().string(not(containsString("<script>alert(1)</script>"))));
    }

    @Test
    @DisplayName("Olmayan ilanın sayfası 404 döner")
    void unknownListingIsNotFound() throws Exception {
        when(service.get(999)).thenThrow(new ListingNotFoundException(999));

        mvc.perform(get("/listings/999")).andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("Sayı olmayan ilan kimliği 400 döner")
    void nonNumericIdIsBadRequest() throws Exception {
        mvc.perform(get("/listings/abc")).andExpect(status().isBadRequest());
    }

    /** Model yılı ve fiyatı verilen, diğer alanları geçerli bir form gönderimi. */
    private static MockHttpServletRequestBuilder form(String modelYear, String price) {
        return post("/listings")
                .param("title", "2022 Renault Clio")
                .param("licenseCode", "3400123")
                .param("brand", "Renault")
                .param("model", "Clio")
                .param("modelYear", modelYear)
                .param("mileageKm", "60000")
                .param("price", price);
    }
}
