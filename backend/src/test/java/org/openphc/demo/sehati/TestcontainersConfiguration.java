package org.openphc.demo.sehati;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * PostgreSQL in a container: postgres:19 (the harness) by default; {@code ./gradlew test -PpgImage=postgres:16} runs the
 * suite against another version (dev's host PostgreSQL is 16).
 */
@TestConfiguration(proxyBeanMethods = false)
public class TestcontainersConfiguration {

    @Bean
    @ServiceConnection
    PostgreSQLContainer postgres() {
        return new PostgreSQLContainer(System.getProperty("sehati.test.postgres-image", "postgres:19"));
    }
}
