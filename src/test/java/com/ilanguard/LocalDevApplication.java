package com.ilanguard;

import org.springframework.boot.SpringApplication;

import com.ilanguard.support.PostgresTestConfig;

/**
 * Uygulamayı yerelde, Docker üzerinde geçici bir PostgreSQL ile başlatır:
 * mvn spring-boot:test-run
 */
public class LocalDevApplication {

    public static void main(String[] args) {
        SpringApplication.from(IlanGuardApplication::main).with(PostgresTestConfig.class).run(args);
    }
}
