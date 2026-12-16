package com.civicos.platform.security;

import com.civicos.platform.AbstractIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Supabase's Data API can reach every table in the public schema that has
 * row-level security off. A table added by a later migration must turn it on.
 */
class RowLevelSecurityTest extends AbstractIntegrationTest {

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void everyPublicTable_hasRowLevelSecurityOn() {
        List<String> open = jdbc.queryForList("""
                SELECT c.relname
                FROM pg_class c
                JOIN pg_namespace n ON n.oid = c.relnamespace
                WHERE n.nspname = 'public'
                  AND c.relkind IN ('r', 'p')
                  AND NOT c.relrowsecurity
                ORDER BY c.relname
                """, String.class);

        assertThat(open).as("tables in public with row-level security off").isEmpty();
    }

    @Test
    void backend_stillReadsItsOwnTables() {
        Integer departments = jdbc.queryForObject("SELECT count(*) FROM departments", Integer.class);

        assertThat(departments).isPositive();
    }
}
