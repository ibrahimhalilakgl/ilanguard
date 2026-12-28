package com.ilanguard.api;

import java.util.Map;
import java.util.TreeMap;

import org.springframework.http.HttpStatus;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import com.ilanguard.listing.ListingNotFoundException;
import com.ilanguard.listing.ListingNotReviewableException;

/**
 * API'de beklenen hata durumlarını anlamlı HTTP kodlarına ve tek biçimli bir gövdeye çevirir.
 * Burada ele alınmayan beklenmedik bir hata 500 olarak dışarı çıkar; bu bir yazılım hatası demektir.
 */
@RestControllerAdvice(basePackages = "com.ilanguard.api")
public class ApiExceptionHandler {

    @ExceptionHandler(MethodArgumentNotValidException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    ApiError validationFailed(MethodArgumentNotValidException exception) {
        Map<String, String> fields = new TreeMap<>();
        for (FieldError error : exception.getBindingResult().getFieldErrors()) {
            fields.putIfAbsent(error.getField(), error.getDefaultMessage());
        }
        return new ApiError("VALIDATION_FAILED", "Gönderilen ilan doğrulanamadı", fields);
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    ApiError malformedRequest() {
        return ApiError.of("MALFORMED_REQUEST", "İstek gövdesi okunamadı: JSON bozuk ya da bir alanın türü yanlış");
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    ApiError invalidParameter(MethodArgumentTypeMismatchException exception) {
        return ApiError.of("INVALID_PARAMETER", "Geçersiz parametre: " + exception.getName());
    }

    @ExceptionHandler(ListingNotFoundException.class)
    @ResponseStatus(HttpStatus.NOT_FOUND)
    ApiError listingNotFound() {
        return ApiError.of("LISTING_NOT_FOUND", "İlan bulunamadı");
    }

    @ExceptionHandler(ListingNotReviewableException.class)
    @ResponseStatus(HttpStatus.CONFLICT)
    ApiError listingNotReviewable() {
        return ApiError.of("LISTING_NOT_REVIEWABLE", "Yalnızca admin onayı bekleyen ilanlar için karar verilebilir");
    }
}
