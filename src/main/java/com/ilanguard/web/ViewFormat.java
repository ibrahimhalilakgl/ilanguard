package com.ilanguard.web;

import java.math.BigDecimal;
import java.text.NumberFormat;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

import org.springframework.stereotype.Component;

/**
 * Şablonlarda kullanılan biçimlendirme yardımcıları: {@code ${@fmt.price(...)}}.
 * Sunucunun diline ve saat dilimine bakmadan Türkiye'ye göre biçimlendirir.
 */
@Component("fmt")
public class ViewFormat {

    private static final Locale TURKISH = Locale.forLanguageTag("tr-TR");
    private static final DateTimeFormatter DATE_TIME =
            DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm").withZone(ZoneId.of("Europe/Istanbul"));

    /** Kuruşu olmayan fiyat kuruşsuz, olan fiyat iki haneli kuruşla yazılır. */
    public String price(BigDecimal price) {
        boolean wholeLira = price.stripTrailingZeros().scale() <= 0;
        NumberFormat format = NumberFormat.getNumberInstance(TURKISH);
        format.setMinimumFractionDigits(wholeLira ? 0 : 2);
        format.setMaximumFractionDigits(2);
        return format.format(price) + " TL";
    }

    public String km(int mileageKm) {
        return NumberFormat.getIntegerInstance(TURKISH).format(mileageKm) + " km";
    }

    public String dateTime(Instant instant) {
        return instant == null ? "" : DATE_TIME.format(instant);
    }
}
