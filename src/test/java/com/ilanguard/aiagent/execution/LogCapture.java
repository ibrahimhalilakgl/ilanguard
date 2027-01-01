package com.ilanguard.aiagent.execution;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.IThrowableProxy;
import ch.qos.logback.classic.spi.ThrowableProxyUtil;
import ch.qos.logback.core.AppenderBase;

import org.slf4j.LoggerFactory;

/**
 * Uygulamanın loglarını bellekte toplar. Ajan uygulamayla aynı JVM'de çalıştığı için kök logger'a bir
 * dinleyici eklemek yeterlidir; log dosyası okumaya gerek kalmaz.
 *
 * <p>Uygulama başladıktan sonra bağlanmalıdır: Spring Boot açılışta log yapılandırmasını sıfırlar.
 */
public final class LogCapture implements LogSource, AutoCloseable {

    /** Yığın izinde her istisna için gösterilecek en çok çerçeve; uygulamanın kendi çerçeveleri her zaman kalır. */
    private static final int FRAMES_PER_EXCEPTION = 6;
    private static final String APPLICATION_PACKAGE = "com.ilanguard";

    private final List<LogEvent> events = new ArrayList<>();
    private final Logger root = (Logger) LoggerFactory.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME);
    private final AppenderBase<ILoggingEvent> appender = new AppenderBase<>() {
        @Override
        protected void append(ILoggingEvent event) {
            if (event.getLevel().isGreaterOrEqual(Level.INFO)) {
                record(event);
            }
        }
    };

    private LogCapture() {
    }

    public static LogCapture attach() {
        LogCapture capture = new LogCapture();
        capture.appender.setContext(capture.root.getLoggerContext());
        capture.appender.setName("ai-agent-log-capture");
        capture.appender.start();
        capture.root.addAppender(capture.appender);
        return capture;
    }

    @Override
    public void close() {
        root.detachAppender(appender);
        appender.stop();
    }

    private void record(ILoggingEvent event) {
        IThrowableProxy throwable = event.getThrowableProxy();
        LogEvent converted = new LogEvent(
                Instant.ofEpochMilli(event.getTimeStamp()),
                event.getLevel().toString(),
                event.getLoggerName(),
                event.getFormattedMessage(),
                throwable == null ? null : shortened(ThrowableProxyUtil.asString(throwable)));
        synchronized (events) {
            events.add(converted);
        }
    }

    @Override
    public int position() {
        synchronized (events) {
            return events.size();
        }
    }

    @Override
    public List<LogEvent> since(int position) {
        synchronized (events) {
            return List.copyOf(events.subList(Math.min(position, events.size()), events.size()));
        }
    }

    /**
     * Yığın izini okunur boyuta indirir: istisna satırları ("Caused by" dahil) ve uygulamanın kendi
     * çerçeveleri korunur; çatı ve sunucu çerçevelerinden her istisna için yalnızca ilk birkaçı kalır.
     */
    static String shortened(String stackTrace) {
        StringBuilder result = new StringBuilder();
        int framesKept = 0;
        int framesDropped = 0;
        for (String line : stackTrace.lines().toList()) {
            boolean frame = line.stripLeading().startsWith("at ");
            if (!frame) {
                if (line.stripLeading().startsWith("...")) {
                    continue;
                }
                framesDropped = appendDropped(result, framesDropped);
                framesKept = 0;
                result.append(line.stripTrailing()).append('\n');
            } else if (framesKept < FRAMES_PER_EXCEPTION || line.contains(APPLICATION_PACKAGE)) {
                framesDropped = appendDropped(result, framesDropped);
                framesKept++;
                result.append("    ").append(line.strip()).append('\n');
            } else {
                framesDropped++;
            }
        }
        appendDropped(result, framesDropped);
        return result.toString().stripTrailing();
    }

    private static int appendDropped(StringBuilder result, int framesDropped) {
        if (framesDropped > 0) {
            result.append("    ... ").append(framesDropped).append(" çerçeve daha\n");
        }
        return 0;
    }
}
