package com.ilanguard.aiagent.execution;

import java.util.List;

import com.ilanguard.aiagent.scenario.Scenario;

/**
 * Çalıştırılan bir senaryonun sonucu.
 *
 * @param steps çalıştırılan adımlar; bir adım başarısız olursa sonrakiler çalıştırılmaz
 * @param logs  senaryo sürerken uygulamanın yazdığı log kayıtları
 */
public record ScenarioResult(Scenario scenario, List<StepResult> steps, List<LogEvent> logs, long durationMs) {

    /** Bütün adımlar çalıştı ve beklentilerin hepsi karşılandı mı? */
    public boolean expectationsMet() {
        return steps.size() == scenario.steps().size() && steps.stream().allMatch(StepResult::passed);
    }

    public boolean serverError() {
        return steps.stream().anyMatch(StepResult::serverError);
    }

    public List<LogEvent> errorLogs() {
        return logs.stream().filter(LogEvent::isError).toList();
    }

    /**
     * Kesin bulgu: uygulama {@code 5xx} döndü ya da logunda hata var. Bunlar senaryonun beklentisinden
     * bağımsızdır; beklentiler karşılansa bile uygulamada beklenmeyen bir davranış olduğunu gösterir.
     */
    public boolean definiteDefect() {
        return serverError() || !errorLogs().isEmpty();
    }

    public boolean passed() {
        return expectationsMet() && !definiteDefect();
    }

    /** Başarısız olan adımın sırası (1'den başlar); beklentiler karşılandıysa 0. */
    public int failedStepNumber() {
        for (int i = 0; i < steps.size(); i++) {
            if (!steps.get(i).passed()) {
                return i + 1;
            }
        }
        return 0;
    }
}
