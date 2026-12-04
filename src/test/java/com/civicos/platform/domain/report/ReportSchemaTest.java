package com.civicos.platform.domain.report;

import com.civicos.platform.AbstractIntegrationTest;
import com.civicos.platform.domain.account.domain.Role;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ReportSchemaTest extends AbstractIntegrationTest {

    @Autowired
    private JdbcTemplate jdbc;

    private long insertEvent() {
        tokenFor(Role.CITIZEN);
        Long userId = jdbc.queryForObject("SELECT max(id) FROM users", Long.class);
        String trackingId = "T-" + UUID.randomUUID().toString().substring(0, 12);
        Long reportId = jdbc.queryForObject("""
                INSERT INTO reports (tracking_id, reporter_id, category_code, description, latitude, longitude,
                                     status, version, idempotency_key, created_at, updated_at)
                VALUES (?, ?, 'GARBAGE', 'x', 28.6, 77.2, 'SUBMITTED', 0, ?, now(), now()) RETURNING id
                """, Long.class, trackingId, userId, UUID.randomUUID());
        return jdbc.queryForObject("""
                INSERT INTO report_events (report_id, actor_id, actor_role, type, to_status, note,
                                           citizen_visible, created_at)
                VALUES (?, ?, 'CITIZEN', 'SUBMITTED', 'SUBMITTED', 'original', true, now()) RETURNING id
                """, Long.class, reportId, userId);
    }

    private String noteOf(long eventId) {
        return jdbc.queryForObject("SELECT note FROM report_events WHERE id = ?", String.class, eventId);
    }

    @Test
    void demoDepartments_areFlagged() {
        List<String> names = jdbc.queryForList("SELECT name FROM departments WHERE is_demo", String.class);
        assertThat(names).hasSize(6).allMatch(name -> name.startsWith("Demo "));
    }

    @Test
    void history_cannotBeUpdated() {
        long id = insertEvent();
        assertThatThrownBy(() -> jdbc.update("UPDATE report_events SET note = 'changed' WHERE id = ?", id))
                .hasMessageContaining("append-only");
        assertThat(noteOf(id)).isEqualTo("original");
    }

    @Test
    void history_cannotBeDeleted() {
        long id = insertEvent();
        assertThatThrownBy(() -> jdbc.update("DELETE FROM report_events WHERE id = ?", id))
                .hasMessageContaining("append-only");
        assertThat(noteOf(id)).isEqualTo("original");
    }

    @Test
    void history_cannotBeTruncated() {
        long id = insertEvent();
        assertThatThrownBy(() -> jdbc.execute("TRUNCATE report_events"))
                .hasMessageContaining("append-only");
        assertThat(noteOf(id)).isEqualTo("original");
    }
}
