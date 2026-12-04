package com.civicos.platform.domain.report;

import com.civicos.platform.domain.account.domain.Role;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** A request Spring itself refuses must keep its 4xx status, not become a server error. */
class MalformedRequestTest extends ReportTestSupport {

    @Test
    void wrongContentType_is415() {
        client.post().uri("/api/v1/reports")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenFor(Role.CITIZEN))
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .contentType(MediaType.TEXT_PLAIN)
                .bodyValue("pothole")
                .exchange()
                .expectStatus().isEqualTo(415)
                .expectBody().jsonPath("$.success").isEqualTo(false)
                .jsonPath("$.error.code").isEqualTo("BAD_REQUEST");
    }

    @Test
    void wrongMethod_is405() {
        Reply reply = call(HttpMethod.DELETE, "/api/v1/staff/reports", tokenFor(Role.ADMIN), null, Map.of());

        assertThat(reply.status()).isEqualTo(405);
        assertThat(reply.errorCode()).isEqualTo("BAD_REQUEST");
    }

    @Test
    void unknownPath_is404() {
        Reply reply = get("/api/v1/staff/reports/CIV-2026-22222222", tokenFor(Role.ADMIN));

        assertThat(reply.status()).isEqualTo(404);
        assertThat(reply.errorCode()).isEqualTo("RESOURCE_NOT_FOUND");
    }
}
