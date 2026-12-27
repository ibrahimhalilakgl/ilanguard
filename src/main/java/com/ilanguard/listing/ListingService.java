package com.ilanguard.listing;

import java.time.Clock;
import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ilanguard.rules.Evaluation;
import com.ilanguard.rules.ListingEvaluator;
import com.ilanguard.rules.ListingStatus;

@Service
public class ListingService {

    private final ListingRepository listings;
    private final ListingEvaluator evaluator;
    private final Clock clock;

    public ListingService(ListingRepository listings, ListingEvaluator evaluator, Clock clock) {
        this.listings = listings;
        this.evaluator = evaluator;
        this.clock = clock;
    }

    /**
     * İlanı kurallara göre değerlendirir ve sonucu ne olursa olsun kaydeder;
     * reddedilen ilanlar da bulgularıyla birlikte saklanır.
     */
    @Transactional
    public Listing submit(NewListing request) {
        Evaluation evaluation = evaluator.evaluate(request.toListingData());
        Listing listing = new Listing(request.title(), request.toListingData(), evaluation, clock.instant());
        return listings.save(listing);
    }

    @Transactional
    public Listing approve(long listingId) {
        Listing listing = get(listingId);
        listing.approve(clock.instant());
        return listing;
    }

    @Transactional
    public Listing reject(long listingId) {
        Listing listing = get(listingId);
        listing.reject(clock.instant());
        return listing;
    }

    @Transactional(readOnly = true)
    public Listing get(long listingId) {
        return listings.findById(listingId).orElseThrow(() -> new ListingNotFoundException(listingId));
    }

    @Transactional(readOnly = true)
    public List<Listing> findAll() {
        return listings.findAllByOrderByCreatedAtDescIdDesc();
    }

    @Transactional(readOnly = true)
    public List<Listing> findByStatus(ListingStatus status) {
        return listings.findByStatusOrderByCreatedAtDescIdDesc(status);
    }
}
