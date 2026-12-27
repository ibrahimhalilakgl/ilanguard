package com.ilanguard.support;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

/**
 * Uygulamayı gerçek bir web sunucusu ve gerçek bir PostgreSQL ile ayağa kaldıran testlerin ortak tabanı.
 * Aynı yapılandırmayı paylaşan testler tek bir uygulama ve veritabanı örneğini kullanır.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(PostgresTestConfig.class)
public abstract class IntegrationTestBase {

    @Value("${local.server.port}")
    protected int port;

    protected String url(String path) {
        return "http://localhost:" + port + path;
    }
}
