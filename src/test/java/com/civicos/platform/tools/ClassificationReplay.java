package com.civicos.platform.tools;

import com.civicos.platform.common.ai.ClassificationPrompt;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Replays labelled complaints through an LLM gateway (Tollgate) with CivicOS's classification
 * prompt, and measures what the gateway's cache does to the answers.
 *
 * <p>Every complaint is sent twice: once normally, and once with the cache off, which gives the
 * model's own answer. A cached answer that differs from the model's own answer is a mistake made
 * by the cache, not by the model.
 *
 * <p>Three prompt styles, each under its own team so their caches are separate:
 * <ul>
 *   <li>{@code today}: CivicOS's prompt before this change (temperature 0.1, the category list
 *       inside the last message).</li>
 *   <li>{@code today-temperature-0}: the same prompt at temperature 0, so the gateway caches it.</li>
 *   <li>{@code new}: {@link ClassificationPrompt}: temperature 0, the category list in the system
 *       message and only the complaint in the last message.</li>
 * </ul>
 *
 * <p>Run: {@code TOLLGATE_ADMIN_SECRET=... ./gradlew replayClassification}. Settings (environment):
 * TOLLGATE_URL (default http://localhost:8080), REPLAY_MODEL (default ollama/qwen2.5-coder),
 * REPLAY_OUT (default build/replay), REPLAY_STYLES (comma-separated, default all three), REPLAY_LABEL (a line
 * describing the setup, added to the report), REPLAY_NAME (report file name, default report).
 */
public final class ClassificationReplay {

    record Complaint(String topic, String kind, Set<String> accepted, String text) {
    }

    record Result(Complaint complaint, String cacheStatus, String served, String own, long millis) {
        boolean fromCache() {
            return cacheStatus.equals("exact") || cacheStatus.equals("semantic");
        }

        boolean servedRight() {
            return complaint.accepted().contains(served);
        }

        boolean ownRight() {
            return complaint.accepted().contains(own);
        }
    }

    private interface Style {
        String name();

        String system();

        String user(String complaint);

        double temperature();

        int maxTokens();

        Optional<String> parse(String answer);
    }

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

    private final String gateway;
    private final String adminSecret;
    private final String model;

    private ClassificationReplay(String gateway, String adminSecret, String model) {
        this.gateway = gateway.replaceAll("/+$", "");
        this.adminSecret = adminSecret;
        this.model = model;
    }

    public static void main(String[] args) throws Exception {
        String secret = System.getenv("TOLLGATE_ADMIN_SECRET");
        if (secret == null || secret.isBlank()) {
            System.err.println("Set TOLLGATE_ADMIN_SECRET to Tollgate's admin secret.");
            System.exit(2);
        }
        String gateway = env("TOLLGATE_URL", "http://localhost:8080");
        String model = env("REPLAY_MODEL", "ollama/qwen2.5-coder");
        Path out = Path.of(env("REPLAY_OUT", "build/replay"));
        Files.createDirectories(out);

        List<String[]> categories = readCategories();
        List<Complaint> complaints = readComplaints();
        // A fixed shuffle: rewordings and repeats arrive mixed, as they would in real use.
        Collections.shuffle(complaints, new Random(7));

        ClassificationReplay replay = new ClassificationReplay(gateway, secret, model);
        StringBuilder report = new StringBuilder();
        report.append("# CivicOS classification replay through Tollgate\n\n")
                .append("Date: ").append(LocalDate.now()).append(". Model: `").append(model).append("` via Tollgate. ")
                .append(complaints.size()).append(" complaints (written for this test, not real traffic), ")
                .append(categories.size()).append(" categories.\n\n");
        Set<String> only = Set.of(env("REPLAY_STYLES", "today,today-temperature-0,new").split(","));
        String label = env("REPLAY_LABEL", "");
        if (!label.isEmpty()) {
            report.append(label).append("\n\n");
        }
        for (Style style : List.of(today(categories, 0.1), today(categories, 0.0), newStyle(categories))) {
            if (!only.contains(style.name())) {
                continue;
            }
            System.out.println("Style " + style.name() + "...");
            List<Result> results = replay.run(style, complaints);
            report.append(summary(style, results));
            writeRows(out.resolve(env("REPLAY_NAME", "report") + "-" + style.name() + ".tsv"), results);
        }
        String name = env("REPLAY_NAME", "report");
        Files.writeString(out.resolve(name + ".md"), report.toString());
        System.out.println(report);
        System.out.println("Wrote " + out.resolve(name + ".md").toAbsolutePath());
    }

    private List<Result> run(Style style, List<Complaint> complaints) throws Exception {
        String team = "civicos-replay-" + style.name() + "-" + System.currentTimeMillis();
        String key = createKey(team);
        List<Result> results = new ArrayList<>();
        for (Complaint complaint : complaints) {
            long start = System.nanoTime();
            HttpResponse<String> cached = chat(key, style, complaint.text(), true);
            long millis = (System.nanoTime() - start) / 1_000_000;
            HttpResponse<String> own = chat(key, style, complaint.text(), false);
            results.add(new Result(complaint,
                    cached.headers().firstValue("X-Tollgate-Cache").orElse("none"),
                    code(style, cached), code(style, own), millis));
            if (results.size() % 25 == 0) {
                System.out.println("  " + results.size() + "/" + complaints.size());
            }
        }
        return results;
    }

    private String createKey(String team) throws Exception {
        String body = JSON.writeValueAsString(Map.of("team", team, "rateLimitPerMinute", 1_000_000));
        HttpResponse<String> response = HTTP.send(HttpRequest.newBuilder(URI.create(gateway + "/admin/keys"))
                .header("Authorization", "Bearer " + adminSecret)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != 200 && response.statusCode() != 201) {
            throw new IllegalStateException("Could not create a Tollgate key: " + response.statusCode() + " " + response.body());
        }
        return JSON.readTree(response.body()).path("key").asText();
    }

    private HttpResponse<String> chat(String key, Style style, String complaint, boolean cache) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", model);
        body.put("messages", List.of(
                Map.of("role", "system", "content", style.system()),
                Map.of("role", "user", "content", style.user(complaint))));
        body.put("temperature", style.temperature());
        body.put("max_tokens", style.maxTokens());
        return HTTP.send(HttpRequest.newBuilder(URI.create(gateway + "/v1/chat/completions"))
                .timeout(Duration.ofSeconds(120))
                .header("Authorization", "Bearer " + key)
                .header("Content-Type", "application/json")
                .header("X-Tollgate-Cache", cache ? "on" : "off")
                .POST(HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(body))).build(),
                HttpResponse.BodyHandlers.ofString());
    }

    private static String code(Style style, HttpResponse<String> response) throws IOException {
        if (response.statusCode() != 200) {
            return "ERROR_" + response.statusCode();
        }
        JsonNode content = JSON.readTree(response.body()).path("choices").path(0).path("message").path("content");
        return style.parse(content.asText("")).orElse("NONE");
    }

    // ---- prompt styles -------------------------------------------------------------------------

    /** CivicOS's prompt before this change, copied from LlmClassificationService at commit 5df399e. */
    private static Style today(List<String[]> categories, double temperature) {
        // findAll() order: the database's, which is id order here.
        String list = categories.stream()
                .map(c -> String.format("- %s [%s]: %s", c[1], c[0], c[2].isEmpty() ? "No description" : c[2]))
                .collect(Collectors.joining("\n"));
        String system = """
                You are a civic complaint classifier for India. Your job is to match a citizen's
                complaint to the most appropriate category from the provided list.
                Respond with ONLY the category code inside square brackets, e.g. [WATER_SUPPLY].
                If no category matches, respond with [NONE].""";
        return new Style() {
            public String name() {
                return temperature == 0.0 ? "today-temperature-0" : "today";
            }

            public String system() {
                return system;
            }

            public String user(String complaint) {
                // The search sends the user's state; UNKNOWN when there is none. One value for all
                // complaints is the case most favourable to caching.
                return String.format("""
                        Available categories:
                        %s

                        Citizen complaint: "%s"
                        State: %s

                        Which category best matches?""", list, complaint, "UNKNOWN");
            }

            public double temperature() {
                return temperature;
            }

            public int maxTokens() {
                return 30;
            }

            public Optional<String> parse(String answer) {
                String code = answer.trim().replaceAll("[\\[\\]]", "").trim();
                return code.isBlank() || code.equalsIgnoreCase("NONE") ? Optional.empty() : Optional.of(code);
            }
        };
    }

    private static Style newStyle(List<String[]> categories) {
        String system = ClassificationPrompt.system(categories.stream()
                .map(c -> new ClassificationPrompt.Category(c[0], c[1], c[2].isEmpty() ? null : c[2]))
                .toList());
        return new Style() {
            public String name() {
                return "new";
            }

            public String system() {
                return system;
            }

            public String user(String complaint) {
                return ClassificationPrompt.user(complaint);
            }

            public double temperature() {
                return 0.0;
            }

            public int maxTokens() {
                return 400;
            }

            public Optional<String> parse(String answer) {
                return ClassificationPrompt.code(answer);
            }
        };
    }

    // ---- report --------------------------------------------------------------------------------

    private static String summary(Style style, List<Result> results) {
        int n = results.size();
        long exact = results.stream().filter(r -> r.cacheStatus().equals("exact")).count();
        long semantic = results.stream().filter(r -> r.cacheStatus().equals("semantic")).count();
        long guard = results.stream().filter(r -> r.cacheStatus().equals("guard")).count();
        List<Result> fromCache = results.stream().filter(Result::fromCache).toList();
        List<Result> cacheChanged = fromCache.stream().filter(r -> !r.served().equals(r.own())).toList();
        long cacheMadeWrong = cacheChanged.stream().filter(r -> r.ownRight() && !r.servedRight()).count();
        long servedRight = results.stream().filter(Result::servedRight).count();
        long ownRight = results.stream().filter(Result::ownRight).count();

        StringBuilder text = new StringBuilder();
        text.append("## Style `").append(style.name()).append("`\n\n")
                .append("| | |\n|---|---|\n")
                .append(row("Answered from cache", count(exact + semantic, n)
                        + " (exact " + exact + ", semantic " + semantic + ")"))
                .append(row("Similar question found, refused by the safety guard", String.valueOf(guard)))
                .append(row("Cached answers that differ from the model's own answer", count(cacheChanged.size(), fromCache.size())))
                .append(row("...of which the model was right and the cache made it wrong", String.valueOf(cacheMadeWrong)))
                .append(row("Right category, as served", count(servedRight, n)))
                .append(row("Right category, model alone (cache off)", count(ownRight, n)))
                .append(row("Median time, answered from cache", median(fromCache) + " ms"))
                .append(row("Median time, answered by the model",
                        median(results.stream().filter(r -> !r.fromCache()).toList()) + " ms"))
                .append('\n');
        if (!cacheChanged.isEmpty()) {
            text.append("Cached answers that differ from the model's own:\n\n")
                    .append("| Complaint | Cache gave | Model gives | Right answer |\n|---|---|---|---|\n");
            for (Result r : cacheChanged) {
                text.append("| ").append(r.complaint().text()).append(" | ").append(r.served()).append(" | ")
                        .append(r.own()).append(" | ").append(String.join(" or ", r.complaint().accepted())).append(" |\n");
            }
            text.append('\n');
        }
        return text.toString();
    }

    private static String row(String label, String value) {
        return "| " + label + " | " + value + " |\n";
    }

    private static String count(long part, long whole) {
        return whole == 0 ? "0" : String.format(Locale.ROOT, "%d of %d (%.0f%%)", part, whole, 100.0 * part / whole);
    }

    private static long median(List<Result> results) {
        if (results.isEmpty()) {
            return 0;
        }
        long[] millis = results.stream().mapToLong(Result::millis).sorted().toArray();
        return millis[millis.length / 2];
    }

    private static void writeRows(Path file, List<Result> results) throws IOException {
        List<String> lines = new ArrayList<>();
        lines.add("topic\tkind\tcache\tserved\tmodel_alone\taccepted\tms\tcomplaint");
        for (Result r : results) {
            lines.add(String.join("\t", r.complaint().topic(), r.complaint().kind(), r.cacheStatus(), r.served(),
                    r.own(), String.join(",", r.complaint().accepted()), String.valueOf(r.millis()), r.complaint().text()));
        }
        Files.write(file, lines, StandardCharsets.UTF_8);
    }

    // ---- input ---------------------------------------------------------------------------------

    private static List<String[]> readCategories() throws IOException {
        return lines("replay/categories.tsv").stream()
                .skip(1) // header
                .map(line -> Arrays.copyOf(line.split("\t", -1), 3))
                .map(c -> new String[]{c[0], c[1], c[2] == null ? "" : c[2]})
                .toList();
    }

    private static List<Complaint> readComplaints() throws IOException {
        return lines("replay/complaints.txt").stream()
                .map(line -> line.split("\\s*\\|\\s*", 4))
                .map(p -> new Complaint(p[0], p[1], Set.of(p[2].split(",")), p[3]))
                .collect(Collectors.toCollection(ArrayList::new));
    }

    /** Non-empty lines that are not comments. */
    private static List<String> lines(String resource) throws IOException {
        try (InputStream in = ClassificationReplay.class.getClassLoader().getResourceAsStream(resource)) {
            if (in == null) {
                throw new IOException("Missing resource " + resource);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8).lines()
                    .filter(line -> !line.isBlank() && !line.startsWith("#"))
                    .toList();
        }
    }

    private static String env(String name, String fallback) {
        String value = System.getenv(name);
        return value == null || value.isBlank() ? fallback : value;
    }
}
