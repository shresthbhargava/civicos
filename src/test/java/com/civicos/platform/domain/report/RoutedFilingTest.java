package com.civicos.platform.domain.report;

import com.civicos.platform.domain.account.domain.Role;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class RoutedFilingTest extends ReportTestSupport {

    private Map<String, Object> roadReport() {
        Map<String, Object> body = validReport();
        body.put("categoryCode", "ROAD_DAMAGE");
        return body;
    }

    private static String key() {
        return UUID.randomUUID().toString();
    }

    @Test
    void roadReport_isRoutedAndRecorded() {
        Reply reply = file(tokenFor(Role.CITIZEN), roadReport(), key());

        assertThat(reply.status()).isEqualTo(201);
        var summary = reply.data().path("summary");
        assertThat(summary.path("status").asText()).isEqualTo("SUBMITTED");
        assertThat(summary.path("departmentCode").asText()).isEqualTo("DEMO_ROADS");
        assertThat(summary.path("wardCode").asText()).isEqualTo("DW-3");
        assertThat(summary.path("wardName").asText()).isEqualTo("Demo Ward 3");
        var history = reply.data().path("history");
        assertThat(history.findValuesAsText("type")).containsExactly("SUBMITTED", "ROUTED");
        assertThat(history.get(1).path("actorLabel").asText()).isEqualTo("Automatic routing");
        assertThat(history.get(1).path("note").asText())
                .isEqualTo("Sent to Demo Municipal Roads Department (Demo Ward 3)");
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM report_events e JOIN reports r ON r.id = e.report_id
                WHERE r.tracking_id = ? AND e.type = 'ROUTED' AND e.actor_id IS NULL AND e.actor_role IS NULL
                """, Integer.class, summary.path("trackingId").asText())).isEqualTo(1);
    }

    @Test
    void otherReport_waitsForTriage() {
        Reply reply = file(tokenFor(Role.CITIZEN), validReport(), key());

        assertThat(reply.data().path("summary").path("wardCode").asText()).isEqualTo("DW-3");
        assertThat(reply.data().path("summary").has("departmentName")).isFalse();
        assertThat(reply.data().path("history").findValuesAsText("type")).containsExactly("SUBMITTED");
    }

    @Test
    void outsideWards_isRefusedAndNotStored() {
        String citizen = tokenFor(Role.CITIZEN);
        Map<String, Object> body = roadReport();
        body.put("latitude", 19.07);
        body.put("longitude", 72.87);

        Reply reply = file(citizen, body, key());

        assertThat(reply.status()).isEqualTo(400);
        assertThat(reply.errorCode()).isEqualTo("OUTSIDE_SERVICE_AREA");
        assertThat(reply.body().path("error").path("message").asText())
                .isEqualTo("This location is outside the demonstration wards.");
        assertThat(get("/api/v1/reports/mine", citizen).data().path("totalItems").asInt()).isZero();
    }

    @Test
    void retry_returnsOriginalAfterRuleChange() {
        String citizen = tokenFor(Role.CITIZEN);
        String key = key();
        Reply first = file(citizen, roadReport(), key);
        Long department = jdbc.queryForObject(
                "SELECT department_id FROM routing_rules WHERE ward_code = 'DW-3' AND category_code = 'ROAD_DAMAGE'",
                Long.class);
        jdbc.update("DELETE FROM routing_rules WHERE ward_code = 'DW-3' AND category_code = 'ROAD_DAMAGE'");
        try {
            Reply second = file(citizen, roadReport(), key);

            assertThat(second.status()).isEqualTo(200);
            assertThat(second.data().path("summary")).isEqualTo(first.data().path("summary"));
        } finally {
            jdbc.update("INSERT INTO routing_rules VALUES ('DW-3', 'ROAD_DAMAGE', ?)", department);
        }
    }

    @Test
    void citizen_neverSeesSuggestedOfficer() {
        Long officerId = accounts.create("o-" + UUID.randomUUID() + "@x.test", "test-only-passphrase",
                "Hidden Officer", Role.OFFICER, jdbc.queryForObject(
                        "SELECT id FROM departments WHERE code = 'DEMO_ROADS'", Long.class)).id();
        jdbc.update("INSERT INTO officer_wards (officer_id, ward_code) VALUES (?, 'DW-3')", officerId);
        String citizen = tokenFor(Role.CITIZEN);

        Reply filed = file(citizen, roadReport(), key());
        String trackingId = filed.data().path("summary").path("trackingId").asText();

        assertThat(filed.body().toString()).doesNotContain("suggestedOfficer").doesNotContain("Hidden Officer");
        assertThat(get("/api/v1/reports/" + trackingId, tokenFor(Role.ADMIN)).data()
                .path("suggestedOfficerId").asLong()).isPositive();
    }

    @Test
    void wards_arePublic() {
        Reply reply = get("/api/v1/wards", null);

        assertThat(reply.status()).isEqualTo(200);
        assertThat(reply.data()).hasSize(4);
        reply.data().forEach(ward -> assertThat(ward.path("geoJson").asText()).contains("Polygon"));
    }

    @org.springframework.beans.factory.annotation.Autowired
    private com.civicos.platform.domain.account.application.AccountService accounts;
}
