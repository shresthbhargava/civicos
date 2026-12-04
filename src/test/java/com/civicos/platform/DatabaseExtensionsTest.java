package com.civicos.platform;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;

class DatabaseExtensionsTest extends AbstractIntegrationTest {

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void bothExtensions_areAvailable() {
        assertThat(jdbc.queryForList(
                "SELECT name FROM pg_available_extensions WHERE name IN ('vector', 'postgis')", String.class))
                .containsExactlyInAnyOrder("vector", "postgis");
    }
}
