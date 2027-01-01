package com.ilanguard.aiagent.execution;

import java.util.List;
import java.util.Map;

import com.ilanguard.aiagent.execution.Diagnosis.Verdict;

/**
 * Senaryoların çalıştırılmasının toplu sonucu.
 *
 * @param results   çalıştırılan her senaryonun sonucu
 * @param diagnoses başarısız senaryoların değerlendirmesi (senaryo kimliği → değerlendirme)
 */
public record ScenarioRun(List<ScenarioResult> results, Map<String, Diagnosis> diagnoses) {

    /** Bir senaryonun nihai sonucu ve raporda görünen adı. */
    public enum Outcome {
        PASSED("✅", "Geçti"),
        DEFECT("❌", "Uygulama hatası"),
        INCONCLUSIVE("❓", "Belirsiz"),
        SCENARIO_ERROR("⚠️", "Senaryo hatası");

        private final String icon;
        private final String label;

        Outcome(String icon, String label) {
            this.icon = icon;
            this.label = label;
        }

        public String icon() {
            return icon;
        }

        public String label() {
            return label;
        }

        /** Aşamayı yalnızca uygulama hatası ve belirsiz sonuç başarısız kılar. */
        public boolean failsTheStage() {
            return this == DEFECT || this == INCONCLUSIVE;
        }
    }

    public Outcome outcomeOf(ScenarioResult result) {
        if (result.passed()) {
            return Outcome.PASSED;
        }
        Diagnosis diagnosis = diagnoses.get(result.scenario().id());
        if (diagnosis == null) {
            return result.definiteDefect() ? Outcome.DEFECT : Outcome.INCONCLUSIVE;
        }
        if (diagnosis.verdict() == Verdict.APPLICATION_DEFECT) {
            return Outcome.DEFECT;
        }
        return diagnosis.verdict() == Verdict.SCENARIO_ERROR ? Outcome.SCENARIO_ERROR : Outcome.INCONCLUSIVE;
    }

    public long count(Outcome outcome) {
        return results.stream().filter(result -> outcomeOf(result) == outcome).count();
    }

    public List<ScenarioResult> notPassed() {
        return results.stream().filter(result -> !result.passed()).toList();
    }

    public boolean failsTheStage() {
        return results.stream().anyMatch(result -> outcomeOf(result).failsTheStage());
    }
}
