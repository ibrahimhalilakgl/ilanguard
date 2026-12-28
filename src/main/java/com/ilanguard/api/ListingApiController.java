package com.ilanguard.api;

import java.net.URI;
import java.util.List;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.ilanguard.listing.Listing;
import com.ilanguard.listing.ListingRequest;
import com.ilanguard.listing.ListingService;
import com.ilanguard.rules.ListingStatus;

import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/listings")
public class ListingApiController {

    private final ListingService service;

    public ListingApiController(ListingService service) {
        this.service = service;
    }

    /**
     * İlanı değerlendirir ve kaydeder. Reddedilen ilan da kaydedildiği için yanıt her durumda 201'dir;
     * sonuç gövdedeki {@code status} ve {@code findings} alanlarından okunur.
     */
    @PostMapping
    public ResponseEntity<ListingResponse> submit(@Valid @RequestBody ListingRequest request) {
        Listing listing = service.submit(request.toNewListing());
        return ResponseEntity
                .created(URI.create("/api/listings/" + listing.getId()))
                .body(ListingResponse.from(listing));
    }

    @GetMapping
    public List<ListingResponse> list(@RequestParam(required = false) ListingStatus status) {
        List<Listing> listings = status == null ? service.findAll() : service.findByStatus(status);
        return listings.stream().map(ListingResponse::from).toList();
    }

    @GetMapping("/{id}")
    public ListingResponse get(@PathVariable long id) {
        return ListingResponse.from(service.get(id));
    }

    @PostMapping("/{id}/approve")
    public ListingResponse approve(@PathVariable long id) {
        return ListingResponse.from(service.approve(id));
    }

    @PostMapping("/{id}/reject")
    public ListingResponse reject(@PathVariable long id) {
        return ListingResponse.from(service.reject(id));
    }
}
