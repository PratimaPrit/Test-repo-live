package com.tomato;

import static org.junit.jupiter.api.Assertions.assertTrue;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.*;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.*;
import org.springframework.transaction.annotation.*;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.postgresql.PostgreSQLContainer;

/** Runs the services against a real PostgreSQL. */
@DataJpaTest(showSql = false, properties = "spring.flyway.enabled=false")
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
public abstract class PostgresTest {
    private static PostgreSQLContainer postgres;
    private static DriverManagerDataSource source;
    private static Flyway flyway;

    @DynamicPropertySource
    static void connection(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", () -> source.getUrl());
        properties.add("spring.datasource.username", () -> source.getUsername());
        properties.add("spring.datasource.password", () -> source.getPassword());
    }

    @BeforeAll
    static void database() {
        String url = System.getenv("TEST_DATABASE_URL"),
                user = System.getenv().getOrDefault("TEST_DATABASE_USER", "postgres"),
                password = System.getenv().getOrDefault("TEST_DATABASE_PASSWORD", "");
        if (url == null) {
            boolean available = DockerClientFactory.instance().isDockerAvailable();
            if (Boolean.getBoolean("requireDockerTests"))
                assertTrue(available, "Docker is required for integration tests in CI.");
            Assumptions.assumeTrue(available, "Provide Docker or TEST_DATABASE_URL for PostgreSQL integration tests.");
            postgres = new PostgreSQLContainer("postgres:17.7-alpine");
            postgres.start();
            url = postgres.getJdbcUrl();
            user = postgres.getUsername();
            password = postgres.getPassword();
        }
        flyway = Flyway.configure()
                .dataSource(url, user, password)
                .schemas("public", "identity", "fulfillment", "payment", "support")
                .createSchemas(false)
                .locations("classpath:db/migration")
                .cleanDisabled(false)
                .load();
        flyway.clean();
        flyway.migrate();
        source = new DriverManagerDataSource(url, user, password);
    }

    @AfterAll
    static void close() {
        if (source != null) flyway.clean();
        if (postgres != null) postgres.stop();
        source = null;
        postgres = null;
    }
}
