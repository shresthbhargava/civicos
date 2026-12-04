package com.civicos.platform.security;

import com.civicos.platform.AbstractIntegrationTest;
import com.civicos.platform.common.security.RateLimiter;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;

import java.net.URI;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;

// Each test uses its own forwarded client address, so their counts do not mix
@TestPropertySource(properties = {
        "civicos.rate-limit.login=10",
        "civicos.rate-limit.register=5",
        "civicos.rate-limit.rti=5"
})
@Import(RateLimitTest.FrozenTime.class)
class RateLimitTest extends AbstractIntegrationTest {

    private static final String FRONTEND = "http://localhost:5173";
    private static final String LOGIN = "/api/v1/auth/login";
    private static final String REGISTER = "/api/v1/auth/register";
    private static final String RTI = "/api/v1/rti/generate";

    // A real clock could start a new window halfway through a test
    @TestConfiguration
    static class FrozenTime {
        @Bean
        @Primary
        RateLimiter frozenRateLimiter() {
            return new RateLimiter(Clock.fixed(Instant.parse("2030-01-01T00:00:00Z"), ZoneOffset.UTC));
        }
    }

    @Autowired
    private WebTestClient webTestClient;

    @LocalServerPort
    private int port;

    @Test
    void login_eleventhAttempt_isLimited() {
        for (int attempt = 1; attempt <= 10; attempt++) {
            login("203.0.113.1").expectStatus().isUnauthorized();
        }

        login("203.0.113.1")
                .expectStatus().isEqualTo(429)
                .expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_JSON)
                .expectHeader().valueEquals(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, FRONTEND)
                .expectBody()
                .jsonPath("$.success").isEqualTo(false)
                .jsonPath("$.error.code").isEqualTo("RATE_LIMITED")
                .jsonPath("$.meta.path").isEqualTo(LOGIN)
                .jsonPath("$.meta.traceId").isNotEmpty();

        // Another client and another route have their own counts
        login("203.0.113.2").expectStatus().isUnauthorized();
        malformed(REGISTER, "203.0.113.1").expectStatus().isBadRequest();
    }

    @Test
    void registerAndRti_sixthAttempt_isLimited() {
        for (String uri : new String[]{REGISTER, RTI}) {
            for (int attempt = 1; attempt <= 5; attempt++) {
                malformed(uri, "203.0.113.3").expectStatus().isBadRequest();
            }
            malformed(uri, "203.0.113.3").expectStatus().isEqualTo(429);
        }
    }

    @Test
    void encodedPath_sharesTheCount() {
        for (int attempt = 1; attempt <= 10; attempt++) {
            login("203.0.113.4").expectStatus().isUnauthorized();
        }

        send(URI.create("http://localhost:" + port + "/api/v1/auth/%6Cogin"), "203.0.113.4")
                .expectStatus().isEqualTo(429);
    }

    @Test
    void forgedForwardedEntries_doNotResetTheCount() {
        // The proxy appends the real address, so only the last entry can be believed
        for (int attempt = 1; attempt <= 10; attempt++) {
            login("198.51.100." + attempt + ", 203.0.113.5").expectStatus().isUnauthorized();
        }

        login("198.51.100.99, 203.0.113.5").expectStatus().isEqualTo(429);
    }

    private WebTestClient.ResponseSpec login(String forwardedFor) {
        return send(URI.create("http://localhost:" + port + LOGIN), forwardedFor);
    }

    private WebTestClient.ResponseSpec send(URI uri, String forwardedFor) {
        return webTestClient.post()
                .uri(uri)
                .header("X-Forwarded-For", forwardedFor)
                .header(HttpHeaders.ORIGIN, FRONTEND)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(Map.of("email", "nobody@x.test", "password", "test-only-passphrase"))
                .exchange();
    }

    private WebTestClient.ResponseSpec malformed(String uri, String forwardedFor) {
        return webTestClient.post()
                .uri(uri)
                .header("X-Forwarded-For", forwardedFor)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("{")
                .exchange();
    }
}
