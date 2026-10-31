package com.aitravelplanner.support;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * Postgres + PostGIS thật cho test (rule 02: Testcontainers). Cùng ảnh với docker-compose.
 * {@code @ServiceConnection} ghi đè datasource, nên test không đụng CSDL dev trong {@code .env}.
 */
@TestConfiguration(proxyBeanMethods = false)
public class PostgisContainerConfig {

    @Bean
    @ServiceConnection
    PostgreSQLContainer<?> postgisContainer() {
        return new PostgreSQLContainer<>(
                DockerImageName.parse("postgis/postgis:16-3.4").asCompatibleSubstituteFor("postgres"));
    }
}
