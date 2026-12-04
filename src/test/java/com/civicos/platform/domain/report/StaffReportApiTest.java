package com.civicos.platform.domain.report;

import com.civicos.platform.domain.account.application.AccountService;
import com.civicos.platform.domain.account.application.LoginRequest;
import com.civicos.platform.domain.account.domain.Role;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;

import static org.assertj.core.api.Assertions.assertThat;

class StaffReportApiTest extends ReportTestSupport {

    @Autowired
    private AccountService accountService;

    private record Officer(Long id, String token, String name) {
    }

    private Officer officerIn(String departmentCode) {
        Long departmentId = departmentCode == null ? null : jdbc.queryForObject(
                "SELECT id FROM departments WHERE code = ?", Long.class, departmentCode);
        String email = "officer-" + UUID.randomUUID() + "@x.test";
        String name = "Officer " + UUID.randomUUID().toString().substring(0, 8);
        Long id = accountService.create(email, "test-only-passphrase", name, Role.OFFICER, departmentId).id();
        jdbc.update("INSERT INTO officer_wards (officer_id, ward_code) SELECT ?, code FROM wards", id);
        return new Officer(id, accountService.login(new LoginRequest(email, "test-only-passphrase")).token(), name);
    }

    private Reply setDepartment(String token, String trackingId, String code, int version) {
        return call(HttpMethod.PUT, "/api/v1/admin/reports/" + trackingId + "/department", token,
                Map.of("departmentCode", code, "version", version), Map.of());
    }

    private Reply transition(String token, String trackingId, Object toStatus, Object version,
                             String note, Long officerId) {
        Map<String, Object> body = new HashMap<>();
        body.put("toStatus", toStatus);
        body.put("version", version);
        body.put("note", note);
        body.put("officerId", officerId);
        return call(HttpMethod.POST, "/api/v1/staff/reports/" + trackingId + "/transitions", token, body, Map.of());
    }

    /** Moves a report along the normal path and returns the version it then has. */
    private int advance(String trackingId, String admin, Officer officer, String upTo) {
        int version = setDepartment(admin, trackingId, "DEMO_ROADS", 0).data().path("version").asInt();
        for (String status : List.of("ACKNOWLEDGED", "ASSIGNED", "IN_PROGRESS")) {
            if (upTo.equals("SUBMITTED")) {
                break;
            }
            Reply reply = transition(officer.token(), trackingId, status, version, null, null);
            assertThat(reply.status()).isEqualTo(200);
            version = reply.data().path("version").asInt();
            if (status.equals(upTo)) {
                break;
            }
        }
        return version;
    }

    @Test
    void fullPath_recordsEveryStep() {
        String citizen = tokenFor(Role.CITIZEN);
        String admin = tokenFor(Role.ADMIN);
        Officer officer = officerIn("DEMO_ROADS");
        String id = fileReport(citizen);

        int version = advance(id, admin, officer, "IN_PROGRESS");
        Reply resolved = transition(officer.token(), id, "RESOLVED", version, "Filled and levelled", null);

        assertThat(resolved.status()).isEqualTo(200);
        assertThat(resolved.data().path("summary").path("status").asText()).isEqualTo("RESOLVED");
        assertThat(resolved.data().path("assignedOfficerId").asLong()).isEqualTo(officer.id());
        assertThat(resolved.data().path("handlerLabel").asText())
                .isEqualTo("Demo officer, Demo Municipal Roads Department, Demo Ward 3");
        var history = resolved.data().path("history");
        assertThat(history.findValuesAsText("type")).containsExactly(
                "SUBMITTED", "DEPARTMENT_SET", "STATUS_CHANGED", "STATUS_CHANGED",
                "STATUS_CHANGED", "STATUS_CHANGED");
        assertThat(history.findValuesAsText("toStatus")).containsExactly(
                "SUBMITTED", "ACKNOWLEDGED", "ASSIGNED", "IN_PROGRESS", "RESOLVED");
        history.forEach(event -> assertThat(event.path("createdAt").asText()).isNotBlank());
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM report_events e JOIN reports r ON r.id = e.report_id
                WHERE r.tracking_id = ? AND e.actor_id IS NOT NULL
                """, Integer.class, id)).isEqualTo(6);
    }

    @Test
    void rejectAndResolve_requireNote() {
        String admin = tokenFor(Role.ADMIN);
        Officer officer = officerIn("DEMO_ROADS");
        String id = fileReport(tokenFor(Role.CITIZEN));
        int version = advance(id, admin, officer, "IN_PROGRESS");

        assertThat(transition(officer.token(), id, "RESOLVED", version, null, null).status()).isEqualTo(400);
        assertThat(transition(officer.token(), id, "RESOLVED", version, "  ", null).status()).isEqualTo(400);
        assertThat(transition(officer.token(), id, "REJECTED", version, null, null).status()).isEqualTo(400);
        assertThat(transition(officer.token(), id, "REJECTED", version, "x".repeat(2001), null).status())
                .isEqualTo(400);
        assertThat(transition(officer.token(), id, "REJECTED", version, "Duplicate", null).status())
                .isEqualTo(200);
    }

    @Test
    void unroutedReport_cannotBeAcknowledged_butCanBeRejected() {
        String admin = tokenFor(Role.ADMIN);
        String id = fileReport(tokenFor(Role.CITIZEN));

        Reply acknowledged = transition(admin, id, "ACKNOWLEDGED", 0, null, null);

        assertThat(acknowledged.status()).isEqualTo(400);
        assertThat(acknowledged.errorCode()).isEqualTo("INVALID_STATUS_TRANSITION");
        assertThat(transition(admin, id, "REJECTED", 0, "Not a civic issue", null).status()).isEqualTo(200);
        assertThat(setDepartment(admin, id, "DEMO_ROADS", 1).status()).isEqualTo(400);
    }

    @Test
    void officerScope() {
        String admin = tokenFor(Role.ADMIN);
        Officer roads = officerIn("DEMO_ROADS");
        Officer water = officerIn("DEMO_WATER");
        Officer nowhere = officerIn(null);
        String unrouted = fileReport(tokenFor(Role.CITIZEN));
        String routed = fileReport(tokenFor(Role.CITIZEN));
        setDepartment(admin, routed, "DEMO_ROADS", 0);

        for (String[] hidden : new String[][]{
                {water.token(), routed}, {roads.token(), unrouted}, {nowhere.token(), routed}}) {
            assertThat(get("/api/v1/reports/" + hidden[1], hidden[0]).status()).isEqualTo(404);
            assertThat(transition(hidden[0], hidden[1], "ACKNOWLEDGED", 0, null, null).status()).isEqualTo(404);
            assertThat(get("/api/v1/staff/reports?size=50", hidden[0]).data().path("items")
                    .findValuesAsText("trackingId")).doesNotContain(hidden[1]);
        }
        assertThat(get("/api/v1/staff/reports?unrouted=true", roads.token()).data().path("totalItems").asInt())
                .isZero();
        assertThat(get("/api/v1/staff/reports?size=50", nowhere.token()).data().path("totalItems").asInt())
                .isZero();
        assertThat(get("/api/v1/staff/reports?size=50", roads.token()).data().path("items")
                .findValuesAsText("trackingId")).contains(routed);
        assertThat(get("/api/v1/staff/reports?unrouted=true&size=50", admin).data().path("items")
                .findValuesAsText("trackingId")).contains(unrouted).doesNotContain(routed);
        assertThat(get("/api/v1/staff/reports?status=SUBMITTED&size=50", admin).data().path("items")
                .findValuesAsText("status")).containsOnly("SUBMITTED");
    }

    @Test
    void officer_cannotAssignOthers_orProgressUnassigned() {
        String admin = tokenFor(Role.ADMIN);
        Officer first = officerIn("DEMO_ROADS");
        Officer second = officerIn("DEMO_ROADS");
        String id = fileReport(tokenFor(Role.CITIZEN));
        int version = advance(id, admin, first, "ACKNOWLEDGED");

        Reply assignOther = transition(first.token(), id, "ASSIGNED", version, null, second.id());
        assertThat(assignOther.status()).isEqualTo(403);

        version = transition(admin, id, "ASSIGNED", version, null, first.id()).data().path("version").asInt();
        assertThat(transition(second.token(), id, "IN_PROGRESS", version, null, null).status()).isEqualTo(403);
        assertThat(transition(first.token(), id, "IN_PROGRESS", version, null, null).status()).isEqualTo(200);
    }

    @Test
    void admin_reassigns_andItIsRecorded() {
        String admin = tokenFor(Role.ADMIN);
        Officer first = officerIn("DEMO_ROADS");
        Officer second = officerIn("DEMO_ROADS");
        String id = fileReport(tokenFor(Role.CITIZEN));
        int version = advance(id, admin, first, "ASSIGNED");
        String uri = "/api/v1/admin/reports/" + id + "/reassign";

        Reply same = call(HttpMethod.POST, uri, admin, Map.of("officerId", first.id(), "version", version), Map.of());
        Reply moved = call(HttpMethod.POST, uri, admin, Map.of("officerId", second.id(), "version", version),
                Map.of());

        assertThat(same.status()).isEqualTo(400);
        assertThat(moved.status()).isEqualTo(200);
        assertThat(moved.data().path("assignedOfficerId").asLong()).isEqualTo(second.id());
        assertThat(moved.data().path("summary").path("status").asText()).isEqualTo("ASSIGNED");
        assertThat(moved.data().path("history").findValuesAsText("type")).endsWith("REASSIGNED");
        assertThat(call(HttpMethod.POST, uri, first.token(),
                Map.of("officerId", first.id(), "version", version + 1), Map.of()).status()).isEqualTo(403);
    }

    @Test
    void staleVersion_conflicts() {
        String admin = tokenFor(Role.ADMIN);
        String id = fileReport(tokenFor(Role.CITIZEN));
        setDepartment(admin, id, "DEMO_ROADS", 0);

        Reply stale = transition(admin, id, "ACKNOWLEDGED", 0, null, null);

        assertThat(stale.status()).isEqualTo(409);
        assertThat(stale.errorCode()).isEqualTo("STALE_VERSION");
        assertThat(eventCount(id)).isEqualTo(2);
    }

    @Test
    void concurrentTransitions_oneWins() {
        String admin = tokenFor(Role.ADMIN);
        for (int round = 0; round < 5; round++) {
            String id = fileReport(tokenFor(Role.CITIZEN));
            int version = setDepartment(admin, id, "DEMO_ROADS", 0).data().path("version").asInt();
            CountDownLatch start = new CountDownLatch(1);
            List<CompletableFuture<Reply>> calls = new ArrayList<>();
            for (String status : List.of("ACKNOWLEDGED", "REJECTED")) {
                calls.add(CompletableFuture.supplyAsync(() -> {
                    try {
                        start.await();
                    } catch (InterruptedException e) {
                        throw new IllegalStateException(e);
                    }
                    return transition(admin, id, status, version, "reason", null);
                }));
            }
            start.countDown();

            assertThat(calls.stream().map(c -> c.join().status()).toList()).containsExactlyInAnyOrder(200, 409);
            assertThat(eventCount(id)).isEqualTo(3);
        }
    }

    @Test
    void failedTransition_writesNothing() {
        String admin = tokenFor(Role.ADMIN);
        String id = fileReport(tokenFor(Role.CITIZEN));
        int version = setDepartment(admin, id, "DEMO_ROADS", 0).data().path("version").asInt();

        assertThat(transition(admin, id, "RESOLVED", version, "done", null).errorCode())
                .isEqualTo("INVALID_STATUS_TRANSITION");

        assertThat(eventCount(id)).isEqualTo(2);
        assertThat(get("/api/v1/reports/" + id, admin).data().path("version").asInt()).isEqualTo(version);
    }

    @Test
    void citizen_seesOutcomeNotInternalNotes() {
        String citizen = tokenFor(Role.CITIZEN);
        String admin = tokenFor(Role.ADMIN);
        Officer officer = officerIn("DEMO_ROADS");
        String id = fileReport(citizen);
        int version = setDepartment(admin, id, "DEMO_ROADS", 0).data().path("version").asInt();
        for (String status : List.of("ACKNOWLEDGED", "ASSIGNED", "IN_PROGRESS")) {
            version = transition(officer.token(), id, status, version, "internal-only " + status, null)
                    .data().path("version").asInt();
        }
        transition(officer.token(), id, "RESOLVED", version, "Filled and levelled", null);

        Reply view = get("/api/v1/reports/" + id, citizen);
        String body = view.body().toString();

        assertThat(body).contains("Filled and levelled")
                .doesNotContain("internal-only")
                .doesNotContain(officer.name())
                .doesNotContain("assignedOfficer")
                .doesNotContain("@x.test");
        assertThat(view.data().path("history").findValuesAsText("actorLabel"))
                .contains("You", "Admin", "Demo officer");
        assertThat(get("/api/v1/reports/" + id, officer.token()).body().toString())
                .contains("internal-only")
                .doesNotContain("@x.test");
    }

    @Test
    void staffRoutes_refuseCitizens() {
        String citizen = tokenFor(Role.CITIZEN);
        String id = fileReport(citizen);

        assertThat(get("/api/v1/staff/reports", citizen).status()).isEqualTo(403);
        assertThat(get("/api/v1/staff/reports", null).status()).isEqualTo(401);
        assertThat(transition(citizen, id, "REJECTED", 0, "x", null).status()).isEqualTo(403);
    }

    @Test
    void departmentRoute_refusesOfficer() {
        Officer officer = officerIn("DEMO_ROADS");
        String id = fileReport(tokenFor(Role.CITIZEN));

        assertThat(setDepartment(officer.token(), id, "DEMO_ROADS", 0).status()).isEqualTo(403);
        assertThat(get("/api/v1/admin/demo-departments", officer.token()).status()).isEqualTo(403);
    }

    @Test
    void admin_listsDemoDepartmentsAndOfficers() {
        String admin = tokenFor(Role.ADMIN);
        Officer officer = officerIn("DEMO_DRAINAGE");

        assertThat(get("/api/v1/admin/demo-departments", admin).data()).hasSize(6);
        Reply officers = get("/api/v1/admin/officers?departmentCode=DEMO_DRAINAGE", admin);
        assertThat(officers.data().findValuesAsText("displayName")).contains(officer.name());
        assertThat(officers.body().toString()).doesNotContain("@x.test");
        assertThat(get("/api/v1/admin/officers", admin).status()).isEqualTo(400);
    }

    @Test
    void badInput_is400() {
        String citizen = tokenFor(Role.CITIZEN);
        String admin = tokenFor(Role.ADMIN);
        Long citizenId = jdbc.queryForObject("SELECT max(id) FROM users WHERE role = 'CITIZEN'", Long.class);
        Officer water = officerIn("DEMO_WATER");
        String id = fileReport(citizen);

        assertThat(setDepartment(admin, id, "NTA_CENTRAL", 0).status()).isEqualTo(400);
        assertThat(setDepartment(admin, id, "NOPE", 0).status()).isEqualTo(404);
        assertThat(transition(admin, id, "BANANA", 0, null, null).status()).isEqualTo(400);
        assertThat(transition(admin, id, null, 0, null, null).status()).isEqualTo(400);
        assertThat(transition(admin, id, "ACKNOWLEDGED", null, null, null).status()).isEqualTo(400);
        assertThat(transition(admin, id, "ACKNOWLEDGED", "abc", null, null).status()).isEqualTo(400);
        for (String query : List.of("status=BANANA", "unrouted=maybe", "page=-1")) {
            assertThat(get("/api/v1/staff/reports?" + query, admin).status()).as(query).isEqualTo(400);
        }

        int version = setDepartment(admin, id, "DEMO_ROADS", 0).data().path("version").asInt();
        version = transition(admin, id, "ACKNOWLEDGED", version, null, null).data().path("version").asInt();
        for (Long officerId : new Long[]{null, citizenId, water.id(), 999_999L}) {
            assertThat(transition(admin, id, "ASSIGNED", version, null, officerId).status())
                    .as("officer " + officerId).isEqualTo(400);
        }
    }
}
