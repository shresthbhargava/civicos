package com.civicos.platform.domain.tracking;

import com.civicos.platform.AbstractIntegrationTest;
import com.civicos.platform.domain.account.domain.Role;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;

import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class OutcomesApiTest extends AbstractIntegrationTest {

    @Autowired
    private WebTestClient client;

    /** Tracks a complaint filed {@code daysAgo} days ago, resolved after {@code daysToResolve} days (or not). */
    private void track(String token, String state, int daysAgo, Integer daysToResolve) {
        LocalDate filed = LocalDate.now().minusDays(daysAgo);
        JsonNode saved = client.post().uri("/api/v1/my/complaints")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(Map.of("state", state, "problem", "Water supply", "body", "Jal Board",
                        "reference", "R-" + UUID.randomUUID().toString().substring(0, 8),
                        "filedOn", filed.toString()))
                .exchange().expectStatus().isCreated()
                .expectBody(JsonNode.class).returnResult().getResponseBody();
        if (daysToResolve != null) {
            client.patch().uri("/api/v1/my/complaints/" + saved.path("data").path("id").asLong())
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                    .contentType(MediaType.APPLICATION_JSON)
                    .bodyValue(Map.of("resolvedOn", filed.plusDays(daysToResolve).toString()))
                    .exchange().expectStatus().isOk();
        }
    }

    private JsonNode outcomes(String state) {
        return client.get().uri(uri -> uri.path("/api/v1/outcomes").queryParam("state", state).build())
                .exchange().expectStatus().isOk()
                .expectBody(JsonNode.class).returnResult().getResponseBody().path("data");
    }

    // Totals only, open to everyone, and never anything that points to a person
    @Test
    void totals_needNoSignIn_andShowNoPersonalDetail() {
        String state = "Outcome State " + UUID.randomUUID().toString().substring(0, 6);
        String token = tokenFor(Role.CITIZEN);
        for (Integer days : new Integer[]{2, 4, 9, 20, 30, null, null}) {
            track(token, state, 40, days);
        }

        JsonNode totals = outcomes(state);

        assertThat(totals.path("tracked").asInt()).isEqualTo(7);
        assertThat(totals.path("resolved").asInt()).isEqualTo(5);
        assertThat(totals.path("medianDays").asInt()).isEqualTo(9);
        assertThat(totals.toString()).doesNotContain("@x.test").doesNotContain("R-").doesNotContain("Jal Board");
    }

    // With only a few, a total would describe one person's complaint
    @Test
    void fewerThanFive_showsNoTotals() {
        String state = "Small State " + UUID.randomUUID().toString().substring(0, 6);
        String token = tokenFor(Role.CITIZEN);
        for (int i = 0; i < 4; i++) {
            track(token, state, 10, 3);
        }

        JsonNode totals = outcomes(state);

        assertThat(totals.has("tracked")).isFalse();
        assertThat(totals.has("medianDays")).isFalse();
        assertThat(totals.path("minimum").asInt()).isEqualTo(5);
    }

    @Test
    void fewerThanFiveResolved_showsCountsButNoMedian() {
        String state = "Slow State " + UUID.randomUUID().toString().substring(0, 6);
        String token = tokenFor(Role.CITIZEN);
        for (Integer days : new Integer[]{3, null, null, null, null, null}) {
            track(token, state, 10, days);
        }

        JsonNode totals = outcomes(state);

        assertThat(totals.path("tracked").asInt()).isEqualTo(6);
        assertThat(totals.path("resolved").asInt()).isEqualTo(1);
        assertThat(totals.has("medianDays")).isFalse();
    }
}
