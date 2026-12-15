package com.civicos.platform.common.ai;

import com.civicos.platform.domain.incident.domain.IncidentCategory;
import com.civicos.platform.domain.incident.domain.IncidentCategoryRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;
import java.util.Optional;

@Slf4j
@Service
public class LlmClassificationService {

    /**
     * Through Tollgate: reuse an answer only for the exact same complaint. Measured on 182 labelled
     * complaints, semantic matches gave a wrong category 2 times in 12 (romanized Hindi complaints
     * looked alike to the embedding model), and a wrong category sends a citizen to the wrong
     * department. Exact repeats were never wrong. Other APIs ignore the header.
     */
    private static final Map<String, String> EXACT_CACHE_ONLY = Map.of("X-Tollgate-Cache", "exact");

    private final AiChatClient ai;
    private final String model;
    private final IncidentCategoryRepository categoryRepository;

    public LlmClassificationService(
            AiChatClient ai,
            @Value("${civicos.ai.classify-model}") String model,
            IncidentCategoryRepository categoryRepository) {
        this.ai = ai;
        this.model = model;
        this.categoryRepository = categoryRepository;
    }

    public Optional<IncidentCategory> classify(String query) {
        if (!ai.isConfigured()) {
            log.warn("AI API key not configured, skipping LLM classification");
            return Optional.empty();
        }

        List<IncidentCategory> categories = categoryRepository.findAll();
        if (categories.isEmpty()) {
            log.warn("No categories in DB for LLM classification");
            return Optional.empty();
        }

        String system = ClassificationPrompt.system(categories.stream()
                .map(c -> new ClassificationPrompt.Category(c.getCode(), c.getName(), c.getDescription()))
                .toList());

        // Temperature 0: the same complaint should always get the same category, which also lets
        // an LLM cache reuse the answer. 400 tokens leaves room for a reasoning model to think first.
        Optional<String> code = ai.complete(model, system, ClassificationPrompt.user(query), 0.0, 400, EXACT_CACHE_ONLY)
                .flatMap(ClassificationPrompt::code);
        if (code.isEmpty()) {
            log.info("LLM could not classify query: {}", query);
            return Optional.empty();
        }

        return categories.stream()
                .filter(c -> c.getCode().equalsIgnoreCase(code.get()))
                .findFirst()
                .or(() -> {
                    log.warn("LLM returned unknown category code: {}", code.get());
                    return Optional.empty();
                });
    }
}
