package com.civicos.platform.common.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Sends chat requests to any OpenAI-compatible API: Groq directly, or an LLM gateway such as
 * Tollgate in front of several providers. Where the calls go is configuration, not code.
 */
@Slf4j
@Component
public class AiChatClient {

    private final URI endpoint;
    private final String apiKey;
    private final Duration timeout;
    private final HttpClient httpClient;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public AiChatClient(
            @Value("${civicos.ai.base-url}") String baseUrl,
            @Value("${civicos.ai.api-key:}") String apiKey,
            @Value("${civicos.ai.timeout:PT20S}") Duration timeout) {
        this.endpoint = URI.create(baseUrl.replaceAll("/+$", "") + "/chat/completions");
        this.apiKey = apiKey;
        this.timeout = timeout;
        this.httpClient = HttpClient.newBuilder().connectTimeout(timeout).build();
    }

    public boolean isConfigured() {
        return apiKey != null && !apiKey.isBlank();
    }

    /** The answer's text, or empty if the call failed or gave no answer. Failures are logged, never thrown. */
    public Optional<String> complete(String model, String system, String user, double temperature, int maxTokens) {
        return complete(model, system, user, temperature, maxTokens, Map.of());
    }

    /** As above, with extra request headers, e.g. for an LLM gateway. Other APIs ignore headers they don't know. */
    public Optional<String> complete(String model, String system, String user, double temperature, int maxTokens,
                                     Map<String, String> headers) {
        try {
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("model", model);
            body.put("messages", List.of(
                    Map.of("role", "system", "content", system),
                    Map.of("role", "user", "content", user)));
            body.put("temperature", temperature);
            body.put("max_tokens", maxTokens);

            HttpRequest.Builder builder = HttpRequest.newBuilder(endpoint)
                    .timeout(timeout)
                    .header("Content-Type", "application/json")
                    .header("Authorization", "Bearer " + apiKey)
                    .POST(HttpRequest.BodyPublishers.ofString(objectMapper.writeValueAsString(body)));
            headers.forEach(builder::header);
            HttpRequest request = builder.build();
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());

            if (response.statusCode() != 200) {
                log.warn("AI API returned status {} for model {}: {}", response.statusCode(), model,
                        abbreviate(response.body()));
                return Optional.empty();
            }
            JsonNode choice = objectMapper.readTree(response.body()).path("choices").path(0);
            String content = choice.path("message").path("content").asText("").trim();
            if (content.isEmpty()) {
                // Reasoning models spend tokens thinking before they answer. If max_tokens runs out
                // first, the answer is empty and finish_reason is "length".
                log.warn("AI API gave an empty answer for model {} (finish_reason {})", model,
                        choice.path("finish_reason").asText("unknown"));
                return Optional.empty();
            }
            return Optional.of(content);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Optional.empty();
        } catch (Exception e) {
            log.warn("AI API call failed for model {}: {}", model, e.getMessage());
            return Optional.empty();
        }
    }

    private static String abbreviate(String text) {
        return text == null || text.length() <= 300 ? text : text.substring(0, 300) + "...";
    }
}
