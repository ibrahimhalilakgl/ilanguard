package com.ilanguard.aiagent.llm;

/**
 * @param text           modelin ürettiği metin (JSON)
 * @param model          yanıtı üreten model
 * @param promptTokens   girdi token sayısı
 * @param outputTokens   çıktı token sayısı
 * @param thinkingTokens modelin yanıt öncesi akıl yürütmeye harcadığı token sayısı
 * @param durationMs     isteğin süresi
 */
public record LlmReply(String text, String model, int promptTokens, int outputTokens, int thinkingTokens,
                       long durationMs) {

    /** Token ve süre bilgisi olmayan yanıt; birim testlerindeki sahte istemciler için. */
    public static LlmReply of(String text) {
        return new LlmReply(text, "sahte-model", 0, 0, 0, 0);
    }
}
