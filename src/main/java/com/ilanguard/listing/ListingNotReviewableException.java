package com.ilanguard.listing;

import com.ilanguard.rules.ListingStatus;

/**
 * Şüpheli durumda olmayan bir ilan için admin kararı verilmeye çalışıldığında fırlatılır (A2).
 */
public class ListingNotReviewableException extends RuntimeException {

    public ListingNotReviewableException(Long listingId, ListingStatus status) {
        super("Listing " + listingId + " is " + status + "; only FLAGGED listings can be reviewed");
    }
}
