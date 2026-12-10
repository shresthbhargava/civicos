package com.civicos.platform.domain.tracking;

import com.civicos.platform.AbstractIntegrationTest;
import com.civicos.platform.domain.account.domain.Role;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.reactive.server.WebTestClient;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class TrackedComplaintApiTest extends AbstractIntegrationTest {

    private static final String URI = "/api/v1/my/complaints";

    @Autowired
    private WebTestClient client;

    @Autowired
    private JdbcTemplate jdbc;

    private record Reply(int status, JsonNode body) {
        JsonNode data() {
            return body == null ? null : body.path("data");
        }
    }

    private Reply call(HttpMethod method, String uri, String token, Object body) {
        WebTestClient.RequestBodySpec spec = client.method(method).uri(uri);
        if (token != null) {
            spec.header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
        }
        WebTestClient.RequestHeadersSpec<?> request =
                body == null ? spec : spec.contentType(MediaType.APPLICATION_JSON).bodyValue(body);
        var result = request.exchange().expectBody(JsonNode.class).returnResult();
        return new Reply(result.getStatus().value(), result.getResponseBody());
    }

    private static Map<String, Object> complaint() {
        Map<String, Object> body = new HashMap<>();
        body.put("state", "Kerala");
        body.put("problem", "Garbage not collected");
        body.put("body", "Municipality");
        body.put("reference", "REF-1");
        body.put("filedOn", LocalDate.now().minusDays(3).toString());
        body.put("limitHours", 72);
        return body;
    }

    @Test
    void signedInUser_savesAndListsOwnComplaints() {
        String token = tokenFor(Role.CITIZEN);

        Reply saved = call(HttpMethod.POST, URI, token, complaint());
        Map<String, Object> second = complaint();
        second.put("reference", "REF-2");
        second.put("limitHours", null);
        call(HttpMethod.POST, URI, token, second);
        Reply list = call(HttpMethod.GET, URI, token, null);

        assertThat(saved.status()).isEqualTo(201);
        assertThat(saved.data().path("id").asLong()).isPositive();
        assertThat(list.data().findValuesAsText("reference")).containsExactly("REF-2", "REF-1");
        assertThat(list.data().get(0).has("limitHours")).isFalse();
        assertThat(list.data().get(1).path("limitHours").asInt()).isEqualTo(72);
        assertThat(list.body().toString()).doesNotContain("@x.test").doesNotContain("userId");
    }

    @Test
    void trackingNeedsSignIn() {
        assertThat(call(HttpMethod.GET, URI, null, null).status()).isEqualTo(401);
        assertThat(call(HttpMethod.POST, URI, null, complaint()).status()).isEqualTo(401);
    }

    @Test
    void anotherUser_cannotSeeOrDelete() {
        String owner = tokenFor(Role.CITIZEN);
        long id = call(HttpMethod.POST, URI, owner, complaint()).data().path("id").asLong();
        String other = tokenFor(Role.CITIZEN);

        assertThat(call(HttpMethod.GET, URI, other, null).data()).isEmpty();
        assertThat(call(HttpMethod.DELETE, URI + "/" + id, other, null).status()).isEqualTo(404);
        assertThat(call(HttpMethod.DELETE, URI + "/" + id, owner, null).status()).isEqualTo(204);
        assertThat(call(HttpMethod.GET, URI, owner, null).data()).isEmpty();
    }

    @Test
    void invalidInput_is400() {
        String token = tokenFor(Role.CITIZEN);
        for (Object[] change : new Object[][]{
                {"reference", "  "}, {"reference", "x".repeat(61)}, {"state", null}, {"problem", "a\u0000b"},
                {"filedOn", null}, {"filedOn", "not-a-date"}, {"filedOn", LocalDate.now().plusDays(5).toString()},
                {"limitHours", 0}, {"limitHours", 100000}}) {
            Map<String, Object> body = complaint();
            body.put((String) change[0], change[1]);
            assertThat(call(HttpMethod.POST, URI, token, body).status()).as(List.of(change[0]).toString()).isEqualTo(400);
        }
        assertThat(call(HttpMethod.GET, URI, token, null).data()).isEmpty();
    }

    @Test
    void owner_marksResolved_andCanReopen() {
        String owner = tokenFor(Role.CITIZEN);
        long id = call(HttpMethod.POST, URI, owner, complaint()).data().path("id").asLong();
        String today = LocalDate.now().toString();

        Reply resolved = call(HttpMethod.PATCH, URI + "/" + id, owner, Map.of("resolvedOn", today));
        String listed = call(HttpMethod.GET, URI, owner, null).data().get(0).path("resolvedOn").asText();
        Map<String, Object> reopen = new HashMap<>();
        reopen.put("resolvedOn", null);
        Reply reopened = call(HttpMethod.PATCH, URI + "/" + id, owner, reopen);

        assertThat(resolved.status()).isEqualTo(200);
        assertThat(resolved.data().path("resolvedOn").asText()).isEqualTo(today);
        assertThat(listed).isEqualTo(today);
        assertThat(reopened.status()).isEqualTo(200);
        assertThat(reopened.data().has("resolvedOn")).isFalse();
    }

    @Test
    void resolvedDate_mustFallBetweenFilingAndToday() {
        String owner = tokenFor(Role.CITIZEN);
        long id = call(HttpMethod.POST, URI, owner, complaint()).data().path("id").asLong();

        for (String date : List.of(LocalDate.now().minusDays(10).toString(),
                LocalDate.now().plusDays(5).toString(), "not-a-date")) {
            assertThat(call(HttpMethod.PATCH, URI + "/" + id, owner, Map.of("resolvedOn", date)).status())
                    .as(date).isEqualTo(400);
        }
    }

    @Test
    void anotherUser_cannotMarkResolved() {
        String owner = tokenFor(Role.CITIZEN);
        long id = call(HttpMethod.POST, URI, owner, complaint()).data().path("id").asLong();
        String other = tokenFor(Role.CITIZEN);

        assertThat(call(HttpMethod.PATCH, URI + "/" + id, other, Map.of("resolvedOn", LocalDate.now().toString()))
                .status()).isEqualTo(404);
        assertThat(call(HttpMethod.GET, URI, owner, null).data().get(0).has("resolvedOn")).isFalse();
    }

    @Test
    void demoReportingTables_areGone() {
        assertThat(jdbc.queryForList("""
                SELECT tablename FROM pg_tables
                WHERE tablename IN ('reports', 'report_events', 'report_categories')
                """, String.class)).isEmpty();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM departments WHERE code LIKE 'DEMO\\_%'", Integer.class))
                .isZero();
    }
}
