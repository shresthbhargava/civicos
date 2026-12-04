package com.civicos.platform.domain.rti;

import com.civicos.platform.AbstractIntegrationTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

// A blank key keeps the test on template questions, whatever the machine's environment holds
@TestPropertySource(properties = "groq.api-key=")
class RtiDraftTest extends AbstractIntegrationTest {

    @Autowired
    private WebTestClient webTestClient;

    @Test
    @DisplayName("RTI draft addresses a generic officer while no official is verified")
    void rtiDraft_usesGenericOfficer() {
        webTestClient.post()
                .uri("/api/v1/rti/generate")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(Map.of(
                        "departmentCode", "NTA_CENTRAL",
                        "categoryCode", "EXAM_IRREGULARITY",
                        "citizenName", "Test Citizen"))
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.data.pioName").isEqualTo("Public Information Officer")
                .jsonPath("$.data.pioDesignation").isEqualTo("Public Information Officer")
                .consumeWith(result -> assertThat(new String(result.getResponseBody()))
                        .doesNotContain("Kharola"));
    }
}
