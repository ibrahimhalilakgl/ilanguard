package com.ilanguard.aiagent.scenario;

import java.util.List;

/**
 * Senaryonun tek bir adımı: uygulamaya gönderilecek bir HTTP isteği ve yanıttan beklenenler.
 *
 * @param path                  uygulama içi adres; {@code {id}} önceki bir adımda saklanan ilan kimliğiyle değiştirilir
 * @param body                  yalnızca {@code POST /api/listings} için gönderilecek gövde metni
 * @param saveId                {@code true} ise yanıttaki ilan kimliği sonraki adımlar için saklanır
 * @param expectedStatus        beklenen HTTP durum kodu; {@code null} ise yalnızca "5xx değil" denetlenir
 * @param expectedListingStatus yanıttaki ilanın beklenen durumu; yoksa {@code null}
 * @param mustHaveFindings      yanıttaki ilanda bulunması gereken bulgu kodları
 * @param mustNotHaveFindings   yanıttaki ilanda bulunmaması gereken bulgu kodları
 * @param expectedError         hata yanıtındaki beklenen {@code error} değeri; yoksa {@code null}
 * @param bodyContains          yanıt gövdesinde geçmesi gereken metinler
 * @param bodyNotContains       yanıt gövdesinde geçmemesi gereken metinler
 */
public record ScenarioStep(
        String description,
        String method,
        String path,
        String body,
        boolean saveId,
        Integer expectedStatus,
        String expectedListingStatus,
        List<String> mustHaveFindings,
        List<String> mustNotHaveFindings,
        String expectedError,
        List<String> bodyContains,
        List<String> bodyNotContains) {

    /** Adımın 5xx denetimi dışında açık bir beklentisi var mı? */
    public boolean hasExplicitExpectation() {
        return expectedStatus != null || expectedListingStatus != null || expectedError != null
                || !mustHaveFindings.isEmpty() || !mustNotHaveFindings.isEmpty()
                || !bodyContains.isEmpty() || !bodyNotContains.isEmpty();
    }
}
