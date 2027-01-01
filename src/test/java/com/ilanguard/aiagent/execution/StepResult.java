package com.ilanguard.aiagent.execution;

import java.util.List;

import com.ilanguard.aiagent.scenario.ScenarioStep;

/**
 * Çalıştırılan bir adımın sonucu.
 *
 * @param path         isteğin gönderildiği adres ({@code {id}} yerine gerçek kimlik konmuş hâli)
 * @param status       yanıtın durum kodu; istek gönderilemediyse {@code null}
 * @param responseBody yanıt gövdesi; istek gönderilemediyse {@code null}
 * @param checks       yapılan denetimler
 * @param error        istek gönderilemediyse nedeni; yoksa {@code null}
 */
public record StepResult(ScenarioStep step, String path, Integer status, String responseBody, long durationMs,
                         List<StepChecker.Check> checks, String error) {

    public boolean passed() {
        return error == null && checks.stream().allMatch(StepChecker.Check::passed);
    }

    public List<StepChecker.Check> failedChecks() {
        return checks.stream().filter(check -> !check.passed()).toList();
    }

    public boolean serverError() {
        return status != null && status >= 500;
    }
}
