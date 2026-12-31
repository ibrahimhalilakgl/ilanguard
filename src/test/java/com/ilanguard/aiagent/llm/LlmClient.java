package com.ilanguard.aiagent.llm;

/**
 * Dil modeline tek bir istek gönderir. Ajanın geri kalanı modeli yalnızca bu arayüz üzerinden görür;
 * böylece birim testlerinde gerçek model yerine sahte bir istemci kullanılabilir.
 */
public interface LlmClient {

    /**
     * @throws LlmException modele ulaşılamazsa ya da model kullanılabilir bir yanıt vermezse
     */
    LlmReply generate(LlmRequest request);
}
