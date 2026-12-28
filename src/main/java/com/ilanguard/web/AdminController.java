package com.ilanguard.web;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import com.ilanguard.listing.ListingNotReviewableException;
import com.ilanguard.listing.ListingService;
import com.ilanguard.rules.ListingStatus;

/**
 * Admin onay ekranı. Kimlik doğrulama bu projenin kapsamı dışındadır.
 */
@Controller
@RequestMapping("/admin")
public class AdminController {

    private final ListingService service;

    public AdminController(ListingService service) {
        this.service = service;
    }

    @GetMapping
    public String review(Model model) {
        model.addAttribute("pending", service.findByStatus(ListingStatus.FLAGGED));
        model.addAttribute("all", service.findAll());
        return "admin/review";
    }

    @PostMapping("/listings/{id}/approve")
    public String approve(@PathVariable long id, RedirectAttributes redirect) {
        try {
            service.approve(id);
            redirect.addFlashAttribute("message", "İlan onaylandı.");
        } catch (ListingNotReviewableException e) {
            redirect.addFlashAttribute("error", "Bu ilan için karar verilemez; durumu değişmiş olabilir.");
        }
        return "redirect:/admin";
    }

    @PostMapping("/listings/{id}/reject")
    public String reject(@PathVariable long id, RedirectAttributes redirect) {
        try {
            service.reject(id);
            redirect.addFlashAttribute("message", "İlan reddedildi.");
        } catch (ListingNotReviewableException e) {
            redirect.addFlashAttribute("error", "Bu ilan için karar verilemez; durumu değişmiş olabilir.");
        }
        return "redirect:/admin";
    }
}
