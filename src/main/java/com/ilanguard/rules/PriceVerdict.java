package com.ilanguard.rules;

public enum PriceVerdict {
    NORMAL,
    SUSPICIOUSLY_LOW,
    SUSPICIOUSLY_HIGH;

    public boolean isAnomaly() {
        return this != NORMAL;
    }
}
