package com.civicos.platform.common.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/** Against a small local HTTP server standing in for an OpenAI-compatible API. */
class AiChatClientTest {

    private HttpServer server;
    private final AtomicReference<String> requestBody = new AtomicReference<>();
    private final AtomicReference<String> authorization = new AtomicReference<>();
    private final AtomicReference<String> cacheHeader = new AtomicReference<>();
    private volatile int status = 200;
    private volatile String answer;

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/chat/completions", exchange -> {
            requestBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            authorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
            cacheHeader.set(exchange.getRequestHeaders().getFirst("X-Tollgate-Cache"));
            byte[] body = answer.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
    }

    private AiChatClient client(String key) {
        // A trailing slash on the base URL must not break the path.
        return new AiChatClient("http://127.0.0.1:" + server.getAddress().getPort() + "/v1/", key,
                Duration.ofSeconds(5));
    }

    private static String completion(String content, String finishReason) {
        return """
                {"choices":[{"message":{"role":"assistant","content":%s},"finish_reason":"%s"}]}"""
                .formatted(content == null ? "null" : "\"" + content + "\"", finishReason);
    }

    @Test
    void sendsTheRequestAndReturnsTheAnswer() throws Exception {
        answer = completion("[ROAD_DAMAGE]", "stop");

        assertThat(client("team-key").complete("fast", "system text", "user text", 0.0, 400))
                .contains("[ROAD_DAMAGE]");

        JsonNode sent = new ObjectMapper().readTree(requestBody.get());
        assertThat(sent.path("model").asText()).isEqualTo("fast");
        assertThat(sent.path("temperature").asDouble()).isEqualTo(0.0);
        assertThat(sent.path("max_tokens").asInt()).isEqualTo(400);
        assertThat(sent.path("messages").get(0).path("content").asText()).isEqualTo("system text");
        assertThat(sent.path("messages").get(1).path("content").asText()).isEqualTo("user text");
        assertThat(authorization.get()).isEqualTo("Bearer team-key");
    }

    @Test
    void extraHeadersAreSent() {
        answer = completion("[ROAD_DAMAGE]", "stop");

        client("team-key").complete("fast", "s", "u", 0.0, 400, java.util.Map.of("X-Tollgate-Cache", "exact"));

        assertThat(cacheHeader.get()).isEqualTo("exact");
    }

    @Test
    void anAnswerCutOffBeforeItBeganIsEmpty() {
        // What a reasoning model returns when max_tokens runs out while it is still thinking.
        answer = completion("", "length");

        assertThat(client("team-key").complete("fast", "s", "u", 0.0, 30)).isEmpty();
    }

    @Test
    void anErrorStatusIsEmptyNotAnException() {
        status = 404;
        answer = "{\"error\":{\"message\":\"model not found\"}}";

        assertThat(client("team-key").complete("retired-model", "s", "u", 0.0, 400)).isEmpty();
    }

    @Test
    void withoutAKeyTheClientIsNotConfigured() {
        assertThat(client("").isConfigured()).isFalse();
        assertThat(client(null).isConfigured()).isFalse();
        assertThat(client("team-key").isConfigured()).isTrue();
    }
}
