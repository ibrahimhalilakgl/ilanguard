package com.ilanguard.aiagent.llm;

/**
 * @param label              isteğin raporda ve kayıt dosyalarında görünen kısa adı (ör. "senaryo-uretimi")
 * @param systemInstruction  modelin rolünü ve uyması gereken kuralları anlatan metin
 * @param prompt             görev ve girdi belgeleri
 * @param responseSchemaJson yanıtın uyması gereken JSON şeması (Gemini şema biçimi)
 */
public record LlmRequest(String label, String systemInstruction, String prompt, String responseSchemaJson) {
}
