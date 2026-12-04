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

    // Listed is not enough: the library must match the server it is installed into
    @Test
    void bothExtensions_load() {
        jdbc.execute("CREATE EXTENSION IF NOT EXISTS vector");
        jdbc.execute("CREATE EXTENSION IF NOT EXISTS postgis");

        assertThat(jdbc.queryForObject("SELECT ST_AsText(ST_MakePoint(1, 2))", String.class))
                .isEqualTo("POINT(1 2)");
    }
}
