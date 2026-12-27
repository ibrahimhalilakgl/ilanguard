package com.ilanguard.listing;

public class ListingNotFoundException extends RuntimeException {

    public ListingNotFoundException(long listingId) {
        super("Listing " + listingId + " not found");
    }
}
