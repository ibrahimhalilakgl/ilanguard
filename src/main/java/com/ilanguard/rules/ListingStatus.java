package com.ilanguard.rules;

public enum ListingStatus {

    /** Hiç bulgu yok ya da admin onayladı; ilan yayında. */
    APPROVED("Onaylandı"),

    /** Şüpheli bulgu var; admin kararı bekliyor. */
    FLAGGED("Admin onayı bekliyor"),

    /** Hatalı veri ya da geçersiz yetki belgesi nedeniyle reddedildi. */
    REJECTED("Reddedildi");

    private final String label;

    ListingStatus(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
