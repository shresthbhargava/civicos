package com.civicos.platform.domain.report;

import com.civicos.platform.domain.account.application.AccountService;
import com.civicos.platform.domain.account.application.LoginRequest;
import com.civicos.platform.domain.account.domain.Role;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class WardScopeTest extends ReportTestSupport {

    @Autowired
    private AccountService accountService;

    private record Officer(Long id, String token) {
    }

    private Officer officer(String departmentCode, String... wards) {
        Long departmentId = jdbc.queryForObject(
                "SELECT id FROM departments WHERE code = ?", Long.class, departmentCode);
        String email = "officer-" + UUID.randomUUID() + "@x.test";
        Long id = accountService.create(email, "test-only-passphrase", "Officer", Role.OFFICER, departmentId).id();
        for (String ward : wards) {
            jdbc.update("INSERT INTO officer_wards (officer_id, ward_code) VALUES (?, ?)", id, ward);
        }
        return new Officer(id, accountService.login(new LoginRequest(email, "test-only-passphrase")).token());
    }

    /** A road report in Demo Ward 3, which routing sends to the roads department. */
    private String roadReport() {
        Map<String, Object> body = validReport();
        body.put("categoryCode", "ROAD_DAMAGE");
        return file(tokenFor(Role.CITIZEN), body, UUID.randomUUID().toString())
                .data().path("summary").path("trackingId").asText();
    }

    private Reply transition(String token, String trackingId, String toStatus, int version, Long officerId) {
        Map<String, Object> body = new HashMap<>();
        body.put("toStatus", toStatus);
        body.put("version", version);
        body.put("officerId", officerId);
        return call(HttpMethod.POST, "/api/v1/staff/reports/" + trackingId + "/transitions", token, body, Map.of());
    }

    private Reply queue(String token) {
        return get("/api/v1/staff/reports?size=50", token);
    }

    @Test
    void wrongWard_getsSame404AsUnknown() {
        Officer elsewhere = officer("DEMO_ROADS", "DW-1");
        String id = roadReport();

        Reply theirs = get("/api/v1/reports/" + id, elsewhere.token());

        assertThat(theirs.status()).isEqualTo(404);
        assertThat(theirs.body().path("error"))
                .isEqualTo(get("/api/v1/reports/CIV-2026-22222222", elsewhere.token()).body().path("error"));
        assertThat(transition(elsewhere.token(), id, "ACKNOWLEDGED", 0, null).status()).isEqualTo(404);
    }

    @Test
    void queue_listsOnlyOwnWards() {
        Officer here = officer("DEMO_ROADS", "DW-3");
        Officer elsewhere = officer("DEMO_ROADS", "DW-1");
        String id = roadReport();

        assertThat(queue(here.token()).data().path("items").findValuesAsText("trackingId")).contains(id);
        assertThat(queue(elsewhere.token()).data().path("items").findValuesAsText("trackingId"))
                .doesNotContain(id);
    }

    @Test
    void admin_cannotAssignOfficerFromAnotherWard() {
        String admin = tokenFor(Role.ADMIN);
        Officer here = officer("DEMO_ROADS", "DW-3");
        Officer elsewhere = officer("DEMO_ROADS", "DW-1");
        String id = roadReport();
        int version = transition(admin, id, "ACKNOWLEDGED", 0, null).data().path("version").asInt();

        assertThat(transition(admin, id, "ASSIGNED", version, elsewhere.id()).status()).isEqualTo(400);
        Reply assigned = transition(admin, id, "ASSIGNED", version, here.id());
        assertThat(assigned.status()).isEqualTo(200);

        Reply reassign = call(HttpMethod.POST, "/api/v1/admin/reports/" + id + "/reassign", admin,
                Map.of("officerId", elsewhere.id(), "version", assigned.data().path("version").asInt()), Map.of());
        assertThat(reassign.status()).isEqualTo(400);

        var inWard = get("/api/v1/admin/officers?departmentCode=DEMO_ROADS&wardCode=DW-3", admin).data()
                .findValuesAsText("id");
        assertThat(inWard).contains(here.id().toString()).doesNotContain(elsewhere.id().toString());
    }

    @Test
    void reportWithoutWard_staysWithDepartment() {
        Officer elsewhere = officer("DEMO_ROADS", "DW-1");
        String id = roadReport();
        // As filed before wards existed
        jdbc.update("UPDATE reports SET ward_code = NULL WHERE tracking_id = ?", id);

        assertThat(get("/api/v1/reports/" + id, elsewhere.token()).status()).isEqualTo(200);
        assertThat(queue(elsewhere.token()).data().path("items").findValuesAsText("trackingId")).contains(id);
        Reply acknowledged = transition(elsewhere.token(), id, "ACKNOWLEDGED", 0, null);
        assertThat(transition(elsewhere.token(), id, "ASSIGNED",
                acknowledged.data().path("version").asInt(), null).status()).isEqualTo(200);
    }

    @Test
    void officerWithoutWards_seesNothing() {
        Officer none = officer("DEMO_ROADS");
        String routed = roadReport();
        String legacy = roadReport();
        jdbc.update("UPDATE reports SET ward_code = NULL WHERE tracking_id = ?", legacy);

        assertThat(get("/api/v1/reports/" + routed, none.token()).status()).isEqualTo(404);
        assertThat(get("/api/v1/reports/" + legacy, none.token()).status()).isEqualTo(404);
        assertThat(queue(none.token()).data().path("totalItems").asInt()).isZero();
    }

    @Test
    void changingDepartment_updatesSuggestion() {
        String admin = tokenFor(Role.ADMIN);
        officer("DEMO_WORKS", "DW-3");
        String id = fileReport(tokenFor(Role.CITIZEN));
        Long suggested = jdbc.queryForObject("""
                SELECT min(u.id) FROM users u JOIN officer_wards o ON o.officer_id = u.id
                JOIN departments d ON d.id = u.department_id
                WHERE d.code = 'DEMO_WORKS' AND o.ward_code = 'DW-3'
                """, Long.class);

        Reply moved = call(HttpMethod.PUT, "/api/v1/admin/reports/" + id + "/department", admin,
                Map.of("departmentCode", "DEMO_WORKS", "version", 0), Map.of());

        assertThat(moved.data().path("suggestedOfficerId").asLong()).isEqualTo(suggested);
    }
}
