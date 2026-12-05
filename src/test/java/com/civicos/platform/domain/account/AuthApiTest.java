package com.civicos.platform.domain.account;

import com.civicos.platform.AbstractIntegrationTest;
import com.civicos.platform.domain.account.application.AccountService;
import com.civicos.platform.domain.account.application.AuthUser;
import com.civicos.platform.domain.account.application.LoginRequest;
import com.civicos.platform.domain.account.application.LoginResponse;
import com.civicos.platform.domain.account.domain.Role;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.reactive.server.WebTestClient;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

class AuthApiTest extends AbstractIntegrationTest {

    private static final String PASSWORD = "test-only-passphrase";

    @Autowired
    private WebTestClient webTestClient;

    @Autowired
    private AccountService accountService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void register_createsCitizen() {
        register("citizen@x.test", PASSWORD)
                .expectStatus().isCreated()
                .expectBody()
                .jsonPath("$.success").isEqualTo(true)
                .jsonPath("$.data.id").isNumber()
                .jsonPath("$.data.email").isEqualTo("citizen@x.test")
                .jsonPath("$.data.displayName").isEqualTo("Test User")
                .jsonPath("$.data.role").isEqualTo("CITIZEN")
                .jsonPath("$.data.passwordHash").doesNotExist()
                .jsonPath("$.data.password").doesNotExist();

        post("/api/v1/auth/register", Map.of(
                "email", "wannabe@x.test",
                "password", PASSWORD,
                "displayName", "Test User",
                "role", "ADMIN"))
                .expectStatus().isCreated()
                .expectBody()
                .jsonPath("$.data.role").isEqualTo("CITIZEN");

        assertThat(jdbcTemplate.queryForObject(
                "SELECT role FROM users WHERE email = 'wannabe@x.test'", String.class))
                .isEqualTo("CITIZEN");
        assertThat(jdbcTemplate.queryForObject(
                "SELECT password_hash FROM users WHERE email = 'wannabe@x.test'", String.class))
                .startsWith("$2")
                .doesNotContain(PASSWORD);
    }

    @Test
    void register_sameEmailDifferentCase_conflicts() {
        register("a@x.test", PASSWORD).expectStatus().isCreated();

        register(" A@X.TEST ", PASSWORD)
                .expectStatus().isEqualTo(409)
                .expectBody()
                .jsonPath("$.success").isEqualTo(false)
                .jsonPath("$.error.code").isEqualTo("EMAIL_ALREADY_REGISTERED");
    }

    @Test
    void register_concurrentSameEmail_oneWins() throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            List<CompletableFuture<Integer>> requests = List.of("race@x.test", "RACE@x.test").stream()
                    .map(email -> CompletableFuture.supplyAsync(() -> {
                        await(start);
                        return register(email, PASSWORD)
                                .returnResult(JsonNode.class)
                                .getStatus()
                                .value();
                    }, executor))
                    .toList();
            start.countDown();

            List<Integer> statuses = List.of(
                    requests.get(0).get(30, TimeUnit.SECONDS),
                    requests.get(1).get(30, TimeUnit.SECONDS));

            assertThat(statuses).containsExactlyInAnyOrder(201, 409);
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void register_passwordLimits() {
        expectValidationFailure(register("short@x.test", "123456789"));
        // 25 characters but 75 UTF-8 bytes, over the BCrypt limit of 72
        expectValidationFailure(register("long@x.test", "क".repeat(25)));

        register("min@x.test", "1234567890").expectStatus().isCreated();
        register("max@x.test", "क".repeat(24)).expectStatus().isCreated();
        post("/api/v1/auth/login", Map.of("email", "max@x.test", "password", "क".repeat(24)))
                .expectStatus().isOk();
    }

    @Test
    void register_invalidInput_isBadRequest() {
        expectValidationFailure(post("/api/v1/auth/register", Map.of()));
        expectValidationFailure(register("not-an-email", PASSWORD));
        expectValidationFailure(register("a".repeat(250) + "@x.test", PASSWORD));
        expectValidationFailure(post("/api/v1/auth/register", Map.of(
                "email", "longname@x.test", "password", PASSWORD, "displayName", "n".repeat(101))));
        expectValidationFailure(register("nul\u0000@x.test", PASSWORD));
        expectValidationFailure(post("/api/v1/auth/register", Map.of(
                "email", "nulname@x.test", "password", PASSWORD, "displayName", "a\u0000b")));

        webTestClient.post()
                .uri("/api/v1/auth/register")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("{not json")
                .exchange()
                .expectStatus().isBadRequest()
                .expectBody()
                .jsonPath("$.success").isEqualTo(false)
                .jsonPath("$.error.code").isEqualTo("BAD_REQUEST");
    }

    @Test
    void login_returnsToken_andStoresOnlyHash() {
        register("login@x.test", PASSWORD).expectStatus().isCreated();

        JsonNode body = post("/api/v1/auth/login", Map.of("email", " LOGIN@X.test ", "password", PASSWORD))
                .expectStatus().isOk()
                .expectBody(JsonNode.class)
                .returnResult()
                .getResponseBody();

        assertThat(body).isNotNull();
        String token = body.at("/data/token").asText();
        // 32 random bytes in unpadded base64url
        assertThat(token).matches("[A-Za-z0-9_-]{43}");
        assertThat(body.at("/data/user/email").asText()).isEqualTo("login@x.test");
        assertThat(body.at("/data/user/role").asText()).isEqualTo("CITIZEN");
        assertThat(Instant.parse(body.at("/data/expiresAt").asText()))
                .isBetween(Instant.now().plus(Duration.ofHours(11)), Instant.now().plus(Duration.ofHours(13)));

        List<String> hashes = jdbcTemplate.queryForList("SELECT token_hash FROM auth_tokens", String.class);
        assertThat(hashes).doesNotContain(token).contains(sha256Hex(token));
    }

    @Test
    void login_wrongPasswordAndUnknownEmail_sameResponse() {
        register("known@x.test", PASSWORD).expectStatus().isCreated();

        JsonNode wrongPassword = failedLogin("known@x.test", "not-the-passphrase");
        JsonNode unknownEmail = failedLogin("nobody@x.test", PASSWORD);
        JsonNode overlongPassword = failedLogin("known@x.test", "क".repeat(25));

        assertThat(wrongPassword.at("/error/code").asText()).isEqualTo("INVALID_CREDENTIALS");
        assertThat(unknownEmail.get("error")).isEqualTo(wrongPassword.get("error"));
        assertThat(overlongPassword.get("error")).isEqualTo(wrongPassword.get("error"));
    }

    @Test
    void login_missingFields_isBadRequest() {
        expectValidationFailure(post("/api/v1/auth/login", Map.of()));
        expectValidationFailure(post("/api/v1/auth/login", Map.of("email", "a@x.test")));
    }

    @Test
    void authenticate_rejectsExpiredAndRevoked() {
        Long userId = accountService.create("officer@x.test", PASSWORD, "Test Officer", Role.OFFICER, null).id();

        LoginResponse expiring = accountService.login(new LoginRequest("officer@x.test", PASSWORD));
        assertThat(accountService.authenticate(expiring.token()))
                .contains(new AuthUser(userId, "officer@x.test", Role.OFFICER, null));
        // The past time comes from the application clock; the database container's clock can differ
        assertThat(jdbcTemplate.update("UPDATE auth_tokens SET expires_at = ? WHERE token_hash = ?",
                Timestamp.from(Instant.now().minusSeconds(60)), sha256Hex(expiring.token())))
                .isEqualTo(1);
        assertThat(accountService.authenticate(expiring.token())).isEmpty();

        LoginResponse revoked = accountService.login(new LoginRequest("officer@x.test", PASSWORD));
        assertThat(accountService.authenticate(revoked.token())).isPresent();
        accountService.logout(revoked.token());
        assertThat(accountService.authenticate(revoked.token())).isEmpty();

        assertThat(accountService.authenticate("nonsense")).isEmpty();
        assertThat(accountService.authenticate(null)).isEmpty();
    }

    private WebTestClient.ResponseSpec register(String email, String password) {
        return post("/api/v1/auth/register",
                Map.of("email", email, "password", password, "displayName", "Test User"));
    }

    private WebTestClient.ResponseSpec post(String uri, Map<String, String> body) {
        return webTestClient.post()
                .uri(uri)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(body)
                .exchange();
    }

    private void expectValidationFailure(WebTestClient.ResponseSpec response) {
        response.expectStatus().isBadRequest()
                .expectBody()
                .jsonPath("$.success").isEqualTo(false)
                .jsonPath("$.error.code").isEqualTo("VALIDATION_FAILED");
    }

    private JsonNode failedLogin(String email, String password) {
        return post("/api/v1/auth/login", Map.of("email", email, "password", password))
                .expectStatus().isUnauthorized()
                .expectBody(JsonNode.class)
                .returnResult()
                .getResponseBody();
    }

    private static void await(CountDownLatch latch) {
        try {
            latch.await();
        } catch (InterruptedException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String sha256Hex(String value) {
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    @Test
    void register_demoDomain_isRefused(@org.springframework.beans.factory.annotation.Autowired
                                       org.springframework.test.web.reactive.server.WebTestClient demoClient) {
        for (String email : new String[]{"admin@demo.civicos.test", " Someone@DEMO.CivicOS.test "}) {
            demoClient.post().uri("/api/v1/auth/register")
                    .bodyValue(java.util.Map.of("email", email, "password", "test-only-passphrase",
                            "displayName", "Someone"))
                    .exchange()
                    .expectStatus().isBadRequest();
        }
    }

    // Tracking needs only a small sign-up: an email and a password
    @Test
    void register_withEmailAndPasswordOnly_succeeds(@org.springframework.beans.factory.annotation.Autowired
                                                    org.springframework.test.web.reactive.server.WebTestClient small) {
        small.post().uri("/api/v1/auth/register")
                .bodyValue(java.util.Map.of("email", "small@x.test", "password", "test-only-passphrase"))
                .exchange()
                .expectStatus().isCreated()
                .expectBody().jsonPath("$.data.displayName").isEqualTo("Member");
    }
}
