package com.ilanguard.aiagent.execution;

import java.time.Instant;

/**
 * Uygulamanın yazdığı tek bir log kaydı.
 *
 * @param level      INFO, WARN ya da ERROR
 * @param stackTrace kayıtla birlikte bir istisna yazıldıysa kısaltılmış yığın izi; yoksa {@code null}
 */
public record LogEvent(Instant time, String level, String logger, String message, String stackTrace) {

    public boolean isError() {
        return "ERROR".equals(level);
    }

    /** Rapor ve dil modeli için tek kayıt: zaman, düzey, kaynak, mesaj ve varsa yığın izi. */
    public String formatted() {
        String line = time + " " + level + " " + logger + " - " + message;
        return stackTrace == null ? line : line + "\n" + stackTrace;
    }
}
