package com.ilanguard.rules;

public enum ListingStatus {
    /** Hiç bulgu yok ya da admin onayladı; ilan yayında. */
    APPROVED,
    /** Şüpheli bulgu var; admin kararı bekliyor. */
    FLAGGED,
    /** Hatalı veri ya da geçersiz yetki belgesi nedeniyle reddedildi. */
    REJECTED
}
