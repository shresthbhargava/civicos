package com.civicos.platform.domain.incident.application;

import com.civicos.platform.AbstractIntegrationTest;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Collections;

/** With an embedding model reachable, a search that matches no keyword goes to the vector query. */
class SemanticSearchTest extends AbstractIntegrationTest {

    private static final String VECTOR = "[1" + String.join("", Collections.nCopies(767, ",0")) + "]";
    private static final HttpServer MODEL = stubModel();

    private static HttpServer stubModel() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
            server.createContext("/api/embeddings", exchange -> {
                byte[] body = ("{\"embedding\":" + VECTOR.replace("1,", "1.0,") + "}")
                        .replace(",0", ",0.0").getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(200, body.length);
                exchange.getResponseBody().write(body);
                exchange.close();
            });
            server.start();
            return server;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @DynamicPropertySource
    static void model(DynamicPropertyRegistry registry) {
        registry.add("ollama.url", () -> "http://localhost:" + MODEL.getAddress().getPort());
    }

    @AfterAll
    static void stop() {
        MODEL.stop(0);
    }

    @Autowired
    private WebTestClient client;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void unmatchedWords_findTheClosestCategory() {
        jdbc.update("UPDATE incident_categories SET embedding = CAST(? AS vector) WHERE code = 'EXAM_IRREGULARITY'",
                VECTOR);
        try {
            client.get().uri("/api/v1/incidents/search?query=zzqx+vvkt")
                    .exchange()
                    .expectStatus().isOk()
                    .expectBody()
                    .jsonPath("$.data.matches[0].categoryCode").isEqualTo("EXAM_IRREGULARITY")
                    .jsonPath("$.data.matches[0].responsibleDepartment.code").isEqualTo("NTA_CENTRAL")
                    .jsonPath("$.data.matches[0].citizenActions").isNotEmpty();
        } finally {
            jdbc.update("UPDATE incident_categories SET embedding = NULL");
        }
    }

    @Test
    void aMeaningMatch_followsTheState_likeAKeywordMatch() {
        String code = jdbc.queryForObject("""
                SELECT c.code FROM incident_categories c
                JOIN incident_category_departments l ON l.incident_category_id = c.id
                JOIN departments d ON d.id = l.department_id AND d.jurisdiction_level = 'STATE'
                ORDER BY c.code, d.jurisdiction_value LIMIT 1
                """, String.class);
        var link = jdbc.queryForMap("""
                SELECT d.code AS department, d.jurisdiction_value AS state FROM incident_categories c
                JOIN incident_category_departments l ON l.incident_category_id = c.id
                JOIN departments d ON d.id = l.department_id AND d.jurisdiction_level = 'STATE'
                WHERE c.code = ? ORDER BY d.jurisdiction_value LIMIT 1
                """, code);
        jdbc.update("UPDATE incident_categories SET embedding = CAST(? AS vector) WHERE code = ?", VECTOR, code);
        try {
            client.get().uri("/api/v1/incidents/search?query=wwkk+jjzz&stateCode=" + link.get("state"))
                    .exchange()
                    .expectStatus().isOk()
                    .expectBody()
                    .jsonPath("$.data.matches.length()").isEqualTo(1)
                    .jsonPath("$.data.matches[0].responsibleDepartment.code").isEqualTo(link.get("department"));
        } finally {
            jdbc.update("UPDATE incident_categories SET embedding = NULL");
        }
    }

    @Test
    void unmatchedWords_withNothingClose_returnNoMatch() {
        client.get().uri("/api/v1/incidents/search?query=qqzz+ppvv")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.data.matches").isEmpty();
    }
}
