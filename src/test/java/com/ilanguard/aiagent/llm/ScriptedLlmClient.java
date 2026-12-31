package com.ilanguard.aiagent.llm;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/** Birim testleri için sahte dil modeli: sıraya konan yanıtları sırayla döner, gelen istekleri kaydeder. */
public final class ScriptedLlmClient implements LlmClient {

    private final Deque<String> replies = new ArrayDeque<>();
    private final List<LlmRequest> requests = new ArrayList<>();

    public ScriptedLlmClient(String... replies) {
        this.replies.addAll(List.of(replies));
    }

    @Override
    public LlmReply generate(LlmRequest request) {
        requests.add(request);
        if (replies.isEmpty()) {
            throw new LlmException("Sahte modelde yanıt kalmadı: " + request.label());
        }
        return LlmReply.of(replies.poll());
    }

    public List<LlmRequest> requests() {
        return requests;
    }
}
