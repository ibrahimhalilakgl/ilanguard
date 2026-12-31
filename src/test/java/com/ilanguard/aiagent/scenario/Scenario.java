package com.ilanguard.aiagent.scenario;

import java.util.List;

/**
 * Dil modelinin ürettiği ve kod tarafından doğrulanmış bir test senaryosu.
 *
 * @param id            ajanın verdiği kimlik (ör. {@code S-K3.2-01})
 * @param requirementId senaryonun sınadığı gereksinim
 * @param technique     kullanılan test tekniği ({@link ScenarioValidator#TECHNIQUES})
 */
public record Scenario(String id, String requirementId, String title, String technique, List<ScenarioStep> steps) {
}
