package com.ilanguard.api;

import java.util.Map;

/**
 * API hata yanıtı. {@code fields} yalnızca alan bazında doğrulama hatalarında doludur.
 */
public record ApiError(String error, String message, Map<String, String> fields) {

    static ApiError of(String error, String message) {
        return new ApiError(error, message, Map.of());
    }
}
