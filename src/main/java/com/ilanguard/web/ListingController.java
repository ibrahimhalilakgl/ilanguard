package com.ilanguard.web;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import com.ilanguard.listing.Listing;
import com.ilanguard.listing.ListingRequest;
import com.ilanguard.listing.ListingService;
import com.ilanguard.reference.ReferencePriceRepository;
import com.ilanguard.rules.ListingStatus;

import jakarta.validation.Valid;

@Controller
@RequestMapping("/listings")
public class ListingController {

    private final ListingService service;
    private final ReferencePriceRepository referencePrices;

    public ListingController(ListingService service, ReferencePriceRepository referencePrices) {
        this.service = service;
        this.referencePrices = referencePrices;
    }

    /** Yayındaki, yani onaylanmış ilanlar. */
    @GetMapping
    public String list(Model model) {
        model.addAttribute("listings", service.findByStatus(ListingStatus.APPROVED));
        return "listings/list";
    }

    @GetMapping("/new")
    public String form(Model model) {
        model.addAttribute("listingRequest", new ListingRequest());
        addSuggestions(model);
        return "listings/form";
    }

    /**
     * Biçimsel hata varsa form hata mesajlarıyla yeniden gösterilir ve ilan kaydedilmez;
     * yoksa ilan değerlendirilir ve sonuç sayfasına yönlendirilir.
     */
    @PostMapping
    public String submit(@Valid @ModelAttribute("listingRequest") ListingRequest request, BindingResult result,
            Model model, RedirectAttributes redirect) {
        if (result.hasErrors()) {
            addSuggestions(model);
            return "listings/form";
        }
        Listing listing = service.submit(request.toNewListing());
        redirect.addFlashAttribute("message", "İlanınız değerlendirildi.");
        return "redirect:/listings/" + listing.getId();
    }

    @GetMapping("/{id}")
    public String detail(@PathVariable long id, Model model) {
        model.addAttribute("listing", service.get(id));
        return "listings/detail";
    }

    private void addSuggestions(Model model) {
        model.addAttribute("brands", referencePrices.findDistinctBrands());
        model.addAttribute("models", referencePrices.findDistinctModels());
    }
}
