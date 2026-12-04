package com.civicos.platform.security;

import com.civicos.platform.AbstractIntegrationTest;
import com.civicos.platform.domain.account.domain.Role;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.test.web.reactive.server.WebTestClient;

import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class AccessRulesTest extends AbstractIntegrationTest {

    private static final String FRONTEND = "http://localhost:5173";

    @Autowired
    private WebTestClient webTestClient;

    @Autowired
    private ApplicationContext applicationContext;

    @Test
    void publicReads_workAnonymously() {
        for (String uri : List.of(
                "/api/v1/status",
                "/api/v1/incidents/categories",
                "/api/v1/departments/NTA_CENTRAL",
                "/api/v1/news/latest",
                "/api/v1/news/edition/today",
                "/api/v1/projects",
                "/api/v1/fiscal-health",
                "/actuator/health",
                "/actuator/info",
                "/swagger-ui/index.html",
                "/v3/api-docs")) {
            call(HttpMethod.GET, uri, null).expectStatus().isOk();
        }
    }

    @Test
    void publicReads_workWithGarbageToken() {
        call(HttpMethod.GET, "/api/v1/projects", "nonsense").expectStatus().isOk();
    }

    @Test
    void publicPosts_reachTheApplicationAnonymously() {
        // A malformed body is rejected by the controller layer, not by security
        for (String uri : List.of("/api/v1/auth/register", "/api/v1/auth/login", "/api/v1/rti/generate")) {
            webTestClient.post()
                    .uri(uri)
                    .contentType(MediaType.APPLICATION_JSON)
                    .bodyValue("{")
                    .exchange()
                    .expectStatus().isBadRequest();
        }
    }

    @Test
    void adminRoutes_enforced() {
        String citizen = tokenFor(Role.CITIZEN);
        String officer = tokenFor(Role.OFFICER);

        record Route(HttpMethod method, String uri) {
        }
        for (Route route : List.of(
                new Route(HttpMethod.POST, "/api/v1/news/fetch"),
                new Route(HttpMethod.POST, "/api/v1/news/edition/generate"),
                new Route(HttpMethod.DELETE, "/api/v1/admin/cache"),
                new Route(HttpMethod.GET, "/actuator/metrics"))) {
            expectUnauthenticated(call(route.method(), route.uri(), null), route.uri());
            expectForbidden(call(route.method(), route.uri(), citizen), route.uri());
            expectForbidden(call(route.method(), route.uri(), officer), route.uri());
        }

        call(HttpMethod.DELETE, "/api/v1/admin/cache", tokenFor(Role.ADMIN)).expectStatus().isOk();
    }

    @Test
    void healthDetails_onlyForAdmins() {
        for (String token : Arrays.asList(null, tokenFor(Role.CITIZEN), tokenFor(Role.OFFICER))) {
            call(HttpMethod.GET, "/actuator/health", token)
                    .expectStatus().isOk()
                    .expectBody()
                    .jsonPath("$.status").isEqualTo("UP")
                    .jsonPath("$.components").doesNotExist();
        }

        call(HttpMethod.GET, "/actuator/health", tokenFor(Role.ADMIN))
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.components.db.status").isEqualTo("UP");
    }

    @Test
    void removedRoutes_neverServe() {
        String admin = tokenFor(Role.ADMIN);

        for (String uri : List.of("/api/v1/complaints/status/SUBMITTED", "/api/v1/status/error-test")) {
            expectUnauthenticated(call(HttpMethod.GET, uri, null), uri);
            expectForbidden(call(HttpMethod.GET, uri, admin), uri);
        }
    }

    @Test
    void meAndLogout() {
        String token = tokenFor(Role.CITIZEN);

        call(HttpMethod.GET, "/api/v1/auth/me", token)
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.success").isEqualTo(true)
                .jsonPath("$.data.id").isNumber()
                .jsonPath("$.data.email").value(email -> assertThat((String) email).startsWith("citizen-"))
                .jsonPath("$.data.displayName").isEqualTo("Test CITIZEN")
                .jsonPath("$.data.role").isEqualTo("CITIZEN");

        call(HttpMethod.POST, "/api/v1/auth/logout", token)
                .expectStatus().isNoContent();

        expectUnauthenticated(call(HttpMethod.GET, "/api/v1/auth/me", token), "/api/v1/auth/me");
        expectUnauthenticated(call(HttpMethod.POST, "/api/v1/auth/logout", null), "/api/v1/auth/logout");
    }

    @Test
    void cors_preflight() {
        preflight(FRONTEND)
                .expectStatus().isOk()
                .expectHeader().valueEquals(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, FRONTEND);

        preflight("https://evil.example")
                .expectHeader().doesNotExist(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN);
    }

    @Test
    void noDefaultUserIsGenerated() {
        assertThat(applicationContext.getBeanNamesForType(UserDetailsService.class)).isEmpty();
    }

    private WebTestClient.ResponseSpec call(HttpMethod method, String uri, String token) {
        return webTestClient.method(method)
                .uri(uri)
                .headers(headers -> {
                    if (token != null) {
                        headers.setBearerAuth(token);
                    }
                })
                .exchange();
    }

    private WebTestClient.ResponseSpec preflight(String origin) {
        return webTestClient.options()
                .uri("/api/v1/auth/me")
                .header(HttpHeaders.ORIGIN, origin)
                .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "GET")
                .header(HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS, "authorization")
                .exchange();
    }

    private static void expectUnauthenticated(WebTestClient.ResponseSpec response, String path) {
        expectFailure(response.expectStatus().isUnauthorized(), "UNAUTHENTICATED", path);
    }

    private static void expectForbidden(WebTestClient.ResponseSpec response, String path) {
        expectFailure(response.expectStatus().isForbidden(), "FORBIDDEN", path);
    }

    private static void expectFailure(WebTestClient.ResponseSpec response, String code, String path) {
        response.expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_JSON)
                .expectBody()
                .jsonPath("$.success").isEqualTo(false)
                .jsonPath("$.error.code").isEqualTo(code)
                .jsonPath("$.meta.path").isEqualTo(path)
                .jsonPath("$.meta.traceId").isNotEmpty();
    }
}
