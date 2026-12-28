package com.ilanguard.web;

import static com.ilanguard.support.TestListings.listing;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import com.ilanguard.listing.Listing;
import com.ilanguard.listing.ListingNotReviewableException;
import com.ilanguard.listing.ListingService;
import com.ilanguard.rules.Finding;
import com.ilanguard.rules.ListingStatus;

/**
 * Admin onay ekranı. Şablon gerçekten işlenir; servis sahte nesnedir.
 */
@WebMvcTest(AdminController.class)
@Import(ViewFormat.class)
class AdminControllerTest {

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private ListingService service;

    @Test
    @DisplayName("Onay bekleyen ilanlar bulguları ve karar düğmeleriyle listelenir")
    void pendingListingsAreShownWithDecisionButtons() throws Exception {
        Listing flagged = listing(42, "Ucuz Clio", Finding.PRICE_SUSPICIOUSLY_LOW);
        Listing approved = listing(41, "Temiz Clio");
        when(service.findByStatus(ListingStatus.FLAGGED)).thenReturn(List.of(flagged));
        when(service.findAll()).thenReturn(List.of(flagged, approved));

        mvc.perform(get("/admin"))
                .andExpect(status().isOk())
                .andExpect(view().name("admin/review"))
                .andExpect(content().string(containsString("id=\"pending-listings\"")))
                .andExpect(content().string(containsString("Ucuz Clio")))
                .andExpect(content().string(containsString("data-finding=\"PRICE_SUSPICIOUSLY_LOW\"")))
                .andExpect(content().string(containsString("action=\"/admin/listings/42/approve\"")))
                .andExpect(content().string(containsString("action=\"/admin/listings/42/reject\"")))
                .andExpect(content().string(containsString("id=\"all-listings\"")))
                .andExpect(content().string(containsString("Temiz Clio")))
                .andExpect(content().string(containsString("data-status=\"APPROVED\"")));
    }

    @Test
    @DisplayName("Bekleyen ilan yoksa ekran bunu söyler")
    void emptyQueueIsExplained() throws Exception {
        when(service.findByStatus(ListingStatus.FLAGGED)).thenReturn(List.of());
        when(service.findAll()).thenReturn(List.of());

        mvc.perform(get("/admin"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Onay bekleyen ilan yok.")))
                .andExpect(content().string(containsString("Henüz ilan gönderilmedi.")));
    }

    @Test
    @DisplayName("A1: Onay, ilanı onaylar ve bilgi mesajıyla ekrana döner")
    void approveRedirectsWithMessage() throws Exception {
        mvc.perform(post("/admin/listings/42/approve"))
                .andExpect(redirectedUrl("/admin"))
                .andExpect(flash().attribute("message", "İlan onaylandı."));

        verify(service).approve(42);
    }

    @Test
    @DisplayName("A1: Ret, ilanı reddeder ve bilgi mesajıyla ekrana döner")
    void rejectRedirectsWithMessage() throws Exception {
        mvc.perform(post("/admin/listings/42/reject"))
                .andExpect(redirectedUrl("/admin"))
                .andExpect(flash().attribute("message", "İlan reddedildi."));

        verify(service).reject(42);
    }

    @Test
    @DisplayName("A2: Onay beklemeyen ilan için karar verilirse hata mesajıyla ekrana dönülür")
    void decisionOnNonFlaggedListingShowsError() throws Exception {
        when(service.approve(42)).thenThrow(new ListingNotReviewableException(42L, ListingStatus.REJECTED));

        mvc.perform(post("/admin/listings/42/approve"))
                .andExpect(redirectedUrl("/admin"))
                .andExpect(flash().attributeExists("error"))
                .andExpect(flash().attributeCount(1));
    }
}
