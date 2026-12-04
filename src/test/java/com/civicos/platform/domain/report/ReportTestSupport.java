package com.civicos.platform.domain.report;

import com.civicos.platform.AbstractIntegrationTest;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.reactive.server.WebTestClient;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Shared HTTP helpers for the report tests. */
abstract class ReportTestSupport extends AbstractIntegrationTest {

    @Autowired
    protected WebTestClient client;

    @Autowired
    protected JdbcTemplate jdbc;

    @Autowired
    protected ObjectMapper json;

    protected record Reply(int status, JsonNode body) {
        JsonNode data() {
            return body.path("data");
        }

        String errorCode() {
            return body.path("error").path("code").asText();
        }
    }

    protected Reply call(HttpMethod method, String uri, String token, Object body, Map<String, String> headers) {
        WebTestClient.RequestBodySpec spec = client.method(method).uri(uri);
        if (token != null) {
            spec.header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
        }
        headers.forEach(spec::header);
        WebTestClient.RequestHeadersSpec<?> request = body == null
                ? spec
                : spec.contentType(MediaType.APPLICATION_JSON).bodyValue(body);
        var result = request.exchange().expectBody().returnResult();
        try {
            byte[] bytes = result.getResponseBody();
            return new Reply(result.getStatus().value(),
                    json.readTree(bytes == null ? new byte[]{'{', '}'} : bytes));
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    protected Reply get(String uri, String token) {
        return call(HttpMethod.GET, uri, token, null, Map.of());
    }

    protected Map<String, Object> validReport() {
        Map<String, Object> body = new HashMap<>();
        // No routing rule, so the report waits for triage
        body.put("categoryCode", "OTHER_INFRASTRUCTURE");
        body.put("description", "Deep pothole near the bus stop");
        body.put("latitude", 28.6139);
        body.put("longitude", 77.2090);
        return body;
    }

    protected Reply file(String token, Object body, String idempotencyKey) {
        return call(HttpMethod.POST, "/api/v1/reports", token, body, Map.of("Idempotency-Key", idempotencyKey));
    }

    protected String fileReport(String token) {
        Reply reply = file(token, validReport(), UUID.randomUUID().toString());
        return reply.data().path("summary").path("trackingId").asText();
    }

    protected int eventCount(String trackingId) {
        return jdbc.queryForObject("""
                SELECT count(*) FROM report_events e JOIN reports r ON r.id = e.report_id
                WHERE r.tracking_id = ?
                """, Integer.class, trackingId);
    }
}
