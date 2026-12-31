package com.ilanguard.aiagent.scenario;

import java.util.List;
import java.util.Map;

/**
 * Senaryo üretiminin sonucu.
 *
 * @param conditions            gereksinim kimliği → modelin çıkardığı test koşulları
 * @param scenarios             denetimden geçen senaryolar
 * @param rejected              düzeltme turlarından sonra da denetimden geçemeyen senaryolar
 * @param uncoveredRequirements geçerli senaryosu olmayan gereksinimler; boş değilse üretim başarısızdır
 * @param repairRounds          modele kaç kez düzeltme isteği gönderildiği
 */
public record ScenarioGeneration(
        Map<String, List<String>> conditions,
        List<Scenario> scenarios,
        List<Rejected> rejected,
        List<String> uncoveredRequirements,
        int repairRounds) {

    /** Denetimden geçemeyen bir senaryo ve nedenleri. */
    public record Rejected(String requirementId, String title, List<String> problems) {
    }

    public boolean complete() {
        return uncoveredRequirements.isEmpty();
    }

    public List<Scenario> scenariosFor(String requirementId) {
        return scenarios.stream().filter(scenario -> scenario.requirementId().equals(requirementId)).toList();
    }
}
