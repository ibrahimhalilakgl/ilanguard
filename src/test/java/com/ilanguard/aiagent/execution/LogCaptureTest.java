package com.ilanguard.aiagent.execution;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@DisplayName("Log yakalayıcı")
class LogCaptureTest {

    private static final Logger LOG = LoggerFactory.getLogger("com.ilanguard.ornek.Servis");

    @Test
    @DisplayName("Bağlandıktan sonra yazılan kayıtlar düzeyi, kaynağı, mesajı ve yığın iziyle toplanır")
    void capturesEventsWrittenWhileAttached() {
        LOG.error("bağlanmadan önce yazılan kayıt");
        try (LogCapture capture = LogCapture.attach()) {
            int start = capture.position();

            LOG.info("İlan {} değerlendirildi", 42);
            LOG.error("Beklenmeyen hata", new IllegalStateException("bozuk durum", new ArithmeticException("/ by zero")));

            List<LogEvent> events = capture.since(start);
            assertThat(events).extracting(LogEvent::level).containsExactly("INFO", "ERROR");
            assertThat(events.get(0).message()).isEqualTo("İlan 42 değerlendirildi");
            assertThat(events.get(0).logger()).isEqualTo("com.ilanguard.ornek.Servis");
            assertThat(events.get(0).stackTrace()).isNull();
            assertThat(events.get(0).isError()).isFalse();
            assertThat(events.get(1).isError()).isTrue();
            assertThat(events.get(1).stackTrace())
                    .startsWith("java.lang.IllegalStateException: bozuk durum")
                    .contains("Caused by: java.lang.ArithmeticException: / by zero")
                    .contains("at com.ilanguard.aiagent.execution.LogCaptureTest.capturesEventsWrittenWhileAttached");
            assertThat(events.get(1).formatted())
                    .contains(" ERROR com.ilanguard.ornek.Servis - Beklenmeyen hata\njava.lang.IllegalStateException");
            assertThat(capture.since(capture.position())).isEmpty();
        }
    }

    @Test
    @DisplayName("Kapatıldıktan sonra yazılan kayıtlar toplanmaz")
    void stopsCapturingWhenClosed() {
        LogCapture capture = LogCapture.attach();
        capture.close();

        LOG.error("kapatıldıktan sonra");

        assertThat(capture.since(0)).isEmpty();
    }

    @Test
    @DisplayName("Yığın izi kısaltılır: istisna satırları ve uygulamanın çerçeveleri kalır, çatı çerçeveleri sayılır")
    void stackTraceIsShortenedButKeepsApplicationFrames() {
        StringBuilder trace = new StringBuilder("java.lang.NullPointerException: fiyat boş\n");
        for (int i = 0; i < 10; i++) {
            trace.append("\tat org.springframework.web.Servlet.method").append(i).append("(Servlet.java:1)\n");
        }
        trace.append("\tat com.ilanguard.rules.ListingEvaluator.evaluate(ListingEvaluator.java:35)\n");
        for (int i = 10; i < 20; i++) {
            trace.append("\tat org.apache.catalina.Valve.method").append(i).append("(Valve.java:1)\n");
        }
        trace.append("Caused by: java.lang.IllegalArgumentException: price\n");
        trace.append("\tat com.ilanguard.rules.PriceAnomalyDetector.evaluate(PriceAnomalyDetector.java:20)\n");
        trace.append("\t... 40 common frames omitted\n");

        String shortened = LogCapture.shortened(trace.toString());

        assertThat(shortened).isEqualTo("""
                java.lang.NullPointerException: fiyat boş
                    at org.springframework.web.Servlet.method0(Servlet.java:1)
                    at org.springframework.web.Servlet.method1(Servlet.java:1)
                    at org.springframework.web.Servlet.method2(Servlet.java:1)
                    at org.springframework.web.Servlet.method3(Servlet.java:1)
                    at org.springframework.web.Servlet.method4(Servlet.java:1)
                    at org.springframework.web.Servlet.method5(Servlet.java:1)
                    ... 4 çerçeve daha
                    at com.ilanguard.rules.ListingEvaluator.evaluate(ListingEvaluator.java:35)
                    ... 10 çerçeve daha
                Caused by: java.lang.IllegalArgumentException: price
                    at com.ilanguard.rules.PriceAnomalyDetector.evaluate(PriceAnomalyDetector.java:20)""");
    }
}
