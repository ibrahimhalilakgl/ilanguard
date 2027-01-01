package com.ilanguard.aiagent.llm;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Dil modeliyle yapılan her konuşmayı diske yazar ve çağrı istatistiklerini toplar.
 *
 * <p>Modelin ne sorulduğunda ne yanıt verdiği sonradan incelenebilsin diye istek ve yanıt metinleri
 * pipeline artifact'ine girer. API anahtarı isteğin metninde bulunmadığı için bu dosyalara yazılmaz.
 */
public final class RecordingLlmClient implements LlmClient {

    /**
     * Tek bir model çağrısının özeti; {@code model} başarısız çağrıda {@code null}. Süre, yanıt veren isteğin
     * değil çağrının tamamının süresidir: yeniden denemeler, beklemeler ve yedek modele geçiş dahildir.
     */
    public record Call(String label, String model, int promptTokens, int outputTokens, int thinkingTokens,
                       long durationMs) {

        public boolean failed() {
            return model == null;
        }
    }

    private final LlmClient delegate;
    private final Path directory;
    private final List<Call> calls = new ArrayList<>();

    public RecordingLlmClient(LlmClient delegate, Path directory) {
        this.delegate = delegate;
        this.directory = directory;
    }

    @Override
    public LlmReply generate(LlmRequest request) {
        String prefix = "%02d-%s".formatted(calls.size() + 1, request.label());
        write(prefix + "-istek.md", "# Sistem talimatı\n\n" + request.systemInstruction() + "\n\n# İstek\n\n"
                + request.prompt());
        long started = System.nanoTime();
        try {
            LlmReply reply = delegate.generate(request);
            calls.add(new Call(request.label(), reply.model(), reply.promptTokens(), reply.outputTokens(),
                    reply.thinkingTokens(), (System.nanoTime() - started) / 1_000_000));
            write(prefix + "-yanit.json", reply.text());
            return reply;
        } catch (LlmException e) {
            calls.add(new Call(request.label(), null, 0, 0, 0, (System.nanoTime() - started) / 1_000_000));
            write(prefix + "-hata.txt", e.getMessage());
            throw e;
        }
    }

    public List<Call> calls() {
        return List.copyOf(calls);
    }

    private void write(String fileName, String content) {
        try {
            Files.createDirectories(directory);
            Files.writeString(directory.resolve(fileName), content);
        } catch (IOException e) {
            throw new UncheckedIOException("Model kaydı yazılamadı: " + fileName, e);
        }
    }
}
