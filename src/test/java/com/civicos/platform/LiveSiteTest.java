package com.civicos.platform;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.reactive.server.WebTestClient;

import java.time.Duration;

/** What the deployed website needs from the backend. */
class LiveSiteTest extends AbstractIntegrationTest {

    @Autowired
    private WebTestClient client;

    @Test
    void theLiveWebsite_mayCallTheApi() {
        client.options().uri("/api/v1/my/complaints")
                .header("Origin", "https://the-civic-record.vercel.app")
                .header("Access-Control-Request-Method", "GET")
                .header("Access-Control-Request-Headers", "authorization")
                .exchange()
                .expectStatus().isOk()
                .expectHeader().valueEquals("Access-Control-Allow-Origin", "https://the-civic-record.vercel.app");
    }

    @Test
    void search_stillAnswers_whenRedisIsDown() {
        redis.stop();

        client.mutate().responseTimeout(Duration.ofSeconds(30)).build()
                .get().uri("/api/v1/incidents/search?query=pothole&stateCode=KA")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.success").isEqualTo(true);
    }
}
