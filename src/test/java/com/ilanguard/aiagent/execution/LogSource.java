package com.ilanguard.aiagent.execution;

import java.util.List;

/**
 * Uygulama loglarının kaynağı. Çalıştırıcı bir senaryoya başlamadan önce konumu alır, senaryo bitince
 * o konumdan sonra yazılan kayıtları ister; böylece her senaryonun kendi logları ayrılır.
 */
public interface LogSource {

    /** Şu ana kadar yazılmış kayıt sayısı. */
    int position();

    /** Verilen konumdan sonra yazılan kayıtlar. */
    List<LogEvent> since(int position);
}
