package com.civicos.platform.domain.report;

import com.civicos.platform.domain.account.domain.Role;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;

import static org.assertj.core.api.Assertions.assertThat;

class CitizenReportApiTest extends ReportTestSupport {

    private static String key() {
        return UUID.randomUUID().toString();
    }

    @Test
    void citizen_filesReport() {
        String citizen = tokenFor(Role.CITIZEN);
        Reply reply = file(citizen, validReport(), key());

        assertThat(reply.status()).isEqualTo(201);
        String trackingId = reply.data().path("summary").path("trackingId").asText();
        assertThat(trackingId).matches("CIV-\\d{4}-[2-9A-HJKMNP-TV-Z]{8}");
        assertThat(reply.data().path("summary").path("status").asText()).isEqualTo("SUBMITTED");
        assertThat(reply.data().path("summary").has("departmentName")).isFalse();
        assertThat(reply.data().path("history")).hasSize(1);
        assertThat(reply.data().path("history").get(0).path("type").asText()).isEqualTo("SUBMITTED");
        assertThat(reply.data().path("history").get(0).path("actorLabel").asText()).isEqualTo("You");
        assertThat(eventCount(trackingId)).isEqualTo(1);
    }

    @Test
    void sameKey_returnsSameReport() {
        String citizen = tokenFor(Role.CITIZEN);
        String key = key();
        Reply first = file(citizen, validReport(), key);
        Reply second = file(citizen, validReport(), key);

        assertThat(second.status()).isEqualTo(200);
        assertThat(second.data().path("summary").path("trackingId"))
                .isEqualTo(first.data().path("summary").path("trackingId"));
        assertThat(get("/api/v1/reports/mine", citizen).data().path("totalItems").asInt()).isEqualTo(1);
    }

    @Test
    void sameKey_concurrently_createsOne() {
        String citizen = tokenFor(Role.CITIZEN);
        String key = key();
        CountDownLatch start = new CountDownLatch(1);
        List<CompletableFuture<Reply>> calls = new ArrayList<>();
        for (int i = 0; i < 2; i++) {
            calls.add(CompletableFuture.supplyAsync(() -> {
                try {
                    start.await();
                } catch (InterruptedException e) {
                    throw new IllegalStateException(e);
                }
                return file(citizen, validReport(), key);
            }));
        }
        start.countDown();
        List<Integer> statuses = calls.stream().map(c -> c.join().status()).toList();

        assertThat(statuses).containsExactlyInAnyOrder(201, 200);
        assertThat(get("/api/v1/reports/mine", citizen).data().path("totalItems").asInt()).isEqualTo(1);
    }

    @Test
    void sameKey_differentUser_createsSeparate() {
        String key = key();
        Reply first = file(tokenFor(Role.CITIZEN), validReport(), key);
        Reply second = file(tokenFor(Role.CITIZEN), validReport(), key);

        assertThat(second.status()).isEqualTo(201);
        assertThat(second.data().path("summary").path("trackingId"))
                .isNotEqualTo(first.data().path("summary").path("trackingId"));
    }

    @Test
    void invalidInput_isRejected() {
        String citizen = tokenFor(Role.CITIZEN);
        List<Map<String, Object>> bad = new ArrayList<>();
        for (Object[] change : new Object[][]{
                {"latitude", 91}, {"latitude", "NaN"}, {"longitude", "abc"}, {"longitude", 181},
                {"latitude", null}, {"description", "   "}, {"description", "x".repeat(5001)},
                {"description", "nul \u0000 byte"}, {"categoryCode", "NOPE"}, {"categoryCode", null},
                {"addressHint", "x".repeat(201)}}) {
            Map<String, Object> body = validReport();
            body.put((String) change[0], change[1]);
            bad.add(body);
        }
        for (Map<String, Object> body : bad) {
            Reply reply = file(citizen, body, key());
            assertThat(reply.status()).as(body.toString().substring(0, Math.min(150, body.toString().length())))
                    .isEqualTo(400);
        }
        assertThat(call(HttpMethod.POST, "/api/v1/reports", citizen, validReport(), Map.of()).status())
                .isEqualTo(400);
        assertThat(file(citizen, validReport(), "not-a-uuid").status()).isEqualTo(400);
        for (String query : List.of("page=-1", "size=0", "page=abc", "page=2147483647")) {
            assertThat(get("/api/v1/reports/mine?" + query, citizen).status()).as(query).isEqualTo(400);
        }
        assertThat(get("/api/v1/reports/mine", citizen).data().path("totalItems").asInt()).isZero();
    }

    @Test
    void longestDescription_isAccepted() {
        Map<String, Object> body = validReport();
        body.put("description", "x".repeat(5000));
        assertThat(file(tokenFor(Role.CITIZEN), body, key()).status()).isEqualTo(201);
    }

    @Test
    void markupAndEmoji_roundTrip() {
        String citizen = tokenFor(Role.CITIZEN);
        Map<String, Object> body = validReport();
        body.put("description", "<script>x</script> 🚧\nsecond line");
        String trackingId = file(citizen, body, key()).data().path("summary").path("trackingId").asText();

        assertThat(get("/api/v1/reports/" + trackingId, citizen).data().path("description").asText())
                .isEqualTo("<script>x</script> 🚧\nsecond line");
    }

    @Test
    void otherCitizen_getsSame404AsUnknown() {
        String trackingId = fileReport(tokenFor(Role.CITIZEN));
        String other = tokenFor(Role.CITIZEN);

        Reply theirs = get("/api/v1/reports/" + trackingId, other);
        Reply unknown = get("/api/v1/reports/CIV-2026-22222222", other);

        assertThat(theirs.status()).isEqualTo(404);
        assertThat(unknown.status()).isEqualTo(404);
        assertThat(theirs.errorCode()).isEqualTo("REPORT_NOT_FOUND").isEqualTo(unknown.errorCode());
        assertThat(theirs.body().path("error").path("message"))
                .isEqualTo(unknown.body().path("error").path("message"));
        assertThat(get("/api/v1/reports/%00", other).status()).isIn(400, 404);
    }

    @Test
    void mine_listsOnlyOwn() {
        String citizen = tokenFor(Role.CITIZEN);
        String first = fileReport(citizen);
        String second = fileReport(citizen);
        fileReport(tokenFor(Role.CITIZEN));

        Reply mine = get("/api/v1/reports/mine?size=500", citizen);

        assertThat(mine.data().path("size").asInt()).isEqualTo(50);
        assertThat(mine.data().path("items").findValuesAsText("trackingId")).containsExactly(second, first);
    }

    @Test
    void onlyCitizensFile() {
        assertThat(file(null, validReport(), key()).status()).isEqualTo(401);
        assertThat(file(tokenFor(Role.OFFICER), validReport(), key()).status()).isEqualTo(403);
        assertThat(file(tokenFor(Role.ADMIN), validReport(), key()).status()).isEqualTo(403);
    }

    @Test
    void categories_arePublic() {
        Reply reply = get("/api/v1/report-categories", null);

        assertThat(reply.status()).isEqualTo(200);
        assertThat(reply.data()).hasSize(6);
    }

    @Test
    void preflight_allowsIdempotencyKey() {
        client.options().uri("/api/v1/reports")
                .header(HttpHeaders.ORIGIN, "http://localhost:5173")
                .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "POST")
                .header(HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS, "authorization,content-type,idempotency-key")
                .exchange()
                .expectStatus().isOk()
                .expectHeader().valueEquals(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, "http://localhost:5173")
                .expectHeader().value(HttpHeaders.ACCESS_CONTROL_ALLOW_HEADERS,
                        allowed -> assertThat(allowed).containsIgnoringCase("idempotency-key"));
    }
}
