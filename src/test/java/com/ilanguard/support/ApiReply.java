package com.ilanguard.support;

import java.net.http.HttpResponse;
import java.util.List;

import com.jayway.jsonpath.JsonPath;

/**
 * REST API yanıtı: durum kodu, başlıklar ve JSON gövdeden JsonPath ile okuma.
 */
public record ApiReply(int status, HttpResponse<String> response) {

    public static ApiReply of(HttpResponse<String> response) {
        return new ApiReply(response.statusCode(), response);
    }

    public String body() {
        return response.body();
    }

    public String header(String name) {
        return response.headers().firstValue(name).orElse(null);
    }

    /** Verilen yoldaki değeri okur; değer JSON null ise null döner, yol yoksa hata verir. */
    public <T> T read(String jsonPath) {
        return JsonPath.read(body(), jsonPath);
    }

    public String text(String jsonPath) {
        return read(jsonPath);
    }

    public long id() {
        return this.<Number>read("$.id").longValue();
    }

    public String listingStatus() {
        return text("$.status");
    }

    public List<String> findingCodes() {
        return read("$.findings[*].code");
    }

    /** Hata yanıtındaki {@code error} kodu. */
    public String error() {
        return text("$.error");
    }

    /** Liste yanıtındaki ilan kimlikleri, yanıttaki sırayla. */
    public List<Long> ids() {
        List<Number> ids = read("$[*].id");
        return ids.stream().map(Number::longValue).toList();
    }
}
