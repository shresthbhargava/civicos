package com.civicos.platform.common.ai;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * The prompt that matches a complaint to a category, and the parsing of the answer.
 *
 * <p>Built so that an LLM cache can reuse answers safely: everything that is the same for every
 * complaint (instructions and the category list, sorted so it never changes order) is in the system
 * message, and the last message is only the complaint. A cache that compares last messages then
 * compares complaints, not 6,000 characters of identical category list.
 */
public final class ClassificationPrompt {

    public record Category(String code, String name, String description) {
    }

    private static final String INSTRUCTIONS = """
            You are a civic complaint classifier for India. Match the citizen's complaint to the most \
            appropriate category from the list below. The next message is the complaint, exactly as the \
            citizen typed it.
            Respond with ONLY the category code inside square brackets, e.g. [WATER_SUPPLY_FAILURE].
            If no category matches, respond with [NONE].

            Categories:
            """;

    private static final Pattern CODE = Pattern.compile("\\[([A-Z][A-Z_]*)]");

    private ClassificationPrompt() {
    }

    public static String system(List<Category> categories) {
        return INSTRUCTIONS + categories.stream()
                .sorted(Comparator.comparing(Category::code))
                .map(c -> String.format("- %s [%s]: %s", c.name(), c.code(),
                        c.description() != null ? c.description() : "No description"))
                .collect(Collectors.joining("\n"));
    }

    /**
     * The complaint exactly as typed, with nothing around it. Measured through Tollgate: wrapped as
     * {@code Citizen complaint: "..."}, the gateway's safety guard saw quoted text that differed
     * between any two complaints and refused every semantic match (quoted text must match exactly,
     * as in {@code Translate "good morning"}).
     */
    public static String user(String complaint) {
        return complaint.strip();
    }

    /** The first bracketed code in the answer, unless it is NONE. Reasoning models may add text around it. */
    public static Optional<String> code(String answer) {
        Matcher matcher = CODE.matcher(answer);
        if (!matcher.find() || matcher.group(1).equals("NONE")) {
            return Optional.empty();
        }
        return Optional.of(matcher.group(1));
    }
}
