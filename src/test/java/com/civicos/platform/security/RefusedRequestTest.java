package com.civicos.platform.security;

import com.civicos.platform.AbstractIntegrationTest;
import com.civicos.platform.domain.account.domain.Role;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;

/** A request Spring itself refuses must keep its 4xx status, not become a server error. */
class RefusedRequestTest extends AbstractIntegrationTest {

    @Autowired
    private WebTestClient client;

    @Test
    void wrongContentType_is415() {
        client.post().uri("/api/v1/auth/login")
                .contentType(MediaType.TEXT_PLAIN)
                .bodyValue("hello")
                .exchange()
                .expectStatus().isEqualTo(415)
                .expectBody().jsonPath("$.success").isEqualTo(false)
                .jsonPath("$.error.code").isEqualTo("BAD_REQUEST");
    }

    @Test
    void wrongMethod_is405() {
        client.method(HttpMethod.GET).uri("/api/v1/admin/cache")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenFor(Role.ADMIN))
                .exchange()
                .expectStatus().isEqualTo(405);
    }

    @Test
    void unknownPath_is404() {
        client.get().uri("/api/v1/admin/nothing-here")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenFor(Role.ADMIN))
                .exchange()
                .expectStatus().isNotFound()
                .expectBody().jsonPath("$.error.code").isEqualTo("RESOURCE_NOT_FOUND");
    }
}
