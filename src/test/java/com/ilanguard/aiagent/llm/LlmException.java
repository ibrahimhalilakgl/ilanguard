package com.ilanguard.aiagent.llm;

/** Dil modeline ulaşılamadığında ya da model kullanılabilir bir yanıt vermediğinde fırlatılır. */
public class LlmException extends RuntimeException {

    public LlmException(String message) {
        super(message);
    }
}
