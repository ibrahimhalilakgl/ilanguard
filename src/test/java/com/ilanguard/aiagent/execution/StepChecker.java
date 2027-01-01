package com.ilanguard.aiagent.execution;

import java.util.ArrayList;
import java.util.List;

import com.ilanguard.aiagent.scenario.ScenarioStep;
import com.ilanguard.aiagent.support.Json;

import tools.jackson.databind.JsonNode;

/**
 * Bir adımın beklentilerini uygulamanın gerçek yanıtıyla karşılaştırır. Dil modeli kullanılmaz: bir
 * senaryonun geçip geçmediğine yalnızca bu denetimler karar verir.
 */
public final class StepChecker {

    private static final int LONGEST_VALUE_IN_MESSAGE = 160;

    /** Tek bir denetimin sonucu: ne bekleniyordu, ne gerçekleşti. */
    public record Check(String name, boolean passed, String expected, String actual) {
    }

    private StepChecker() {
    }

    /**
     * Her adımda, senaryo istemese de, yanıtın {@code 5xx} olmadığı denetlenir (R1).
     */
    public static List<Check> check(ScenarioStep step, int status, String body) {
        List<Check> checks = new ArrayList<>();
        checks.add(new Check("sunucu hatası yok", status < 500, "5xx dışında bir durum kodu", "HTTP " + status));
        if (step.expectedStatus() != null) {
            checks.add(new Check("durum kodu", status == step.expectedStatus(),
                    "HTTP " + step.expectedStatus(), "HTTP " + status));
        }

        boolean needsJson = step.expectedListingStatus() != null || step.expectedError() != null
                || !step.mustHaveFindings().isEmpty() || !step.mustNotHaveFindings().isEmpty();
        if (needsJson) {
            JsonNode json = objectOrNull(body);
            if (json == null) {
                checks.add(new Check("yanıt biçimi", false, "JSON nesnesi", shorten(body)));
            } else {
                jsonChecks(step, json, checks);
            }
        }

        for (String text : step.bodyContains()) {
            checks.add(new Check("gövdede var", body.contains(text), "\"" + shorten(text) + "\" geçmeli",
                    body.contains(text) ? "geçiyor" : "geçmiyor"));
        }
        for (String text : step.bodyNotContains()) {
            checks.add(new Check("gövdede yok", !body.contains(text), "\"" + shorten(text) + "\" geçmemeli",
                    body.contains(text) ? "geçiyor" : "geçmiyor"));
        }
        return List.copyOf(checks);
    }

    private static void jsonChecks(ScenarioStep step, JsonNode json, List<Check> checks) {
        if (step.expectedListingStatus() != null) {
            String actual = Json.string(json, "status");
            checks.add(new Check("ilan durumu", step.expectedListingStatus().equals(actual),
                    step.expectedListingStatus(), String.valueOf(actual)));
        }
        if (step.expectedError() != null) {
            String actual = Json.string(json, "error");
            checks.add(new Check("hata kodu", step.expectedError().equals(actual),
                    step.expectedError(), String.valueOf(actual)));
        }
        if (!step.mustHaveFindings().isEmpty() || !step.mustNotHaveFindings().isEmpty()) {
            List<String> codes = new ArrayList<>();
            for (JsonNode finding : json.path("findings")) {
                String code = Json.string(finding, "code");
                if (code != null) {
                    codes.add(code);
                }
            }
            String actual = "bulgular: " + (codes.isEmpty() ? "yok" : String.join(", ", codes));
            for (String code : step.mustHaveFindings()) {
                checks.add(new Check("bulgu var", codes.contains(code), code + " bulunmalı", actual));
            }
            for (String code : step.mustNotHaveFindings()) {
                checks.add(new Check("bulgu yok", !codes.contains(code), code + " bulunmamalı", actual));
            }
        }
    }

    private static JsonNode objectOrNull(String body) {
        try {
            JsonNode json = Json.parse(body);
            return json.isObject() ? json : null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    static String shorten(String text) {
        String singleLine = text.replaceAll("\\s+", " ").strip();
        return singleLine.length() <= LONGEST_VALUE_IN_MESSAGE
                ? singleLine
                : singleLine.substring(0, LONGEST_VALUE_IN_MESSAGE) + "…";
    }
}
