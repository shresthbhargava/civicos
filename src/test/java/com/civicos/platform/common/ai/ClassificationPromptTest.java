package com.civicos.platform.common.ai;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ClassificationPromptTest {

    private static final ClassificationPrompt.Category ROADS =
            new ClassificationPrompt.Category("ROAD_DAMAGE", "Road Infrastructure Damage", "Potholes");
    private static final ClassificationPrompt.Category WATER =
            new ClassificationPrompt.Category("WATER_SUPPLY_FAILURE", "Water Supply Failure", null);

    @Test
    void systemMessageIsTheSameWhateverOrderTheCategoriesComeIn() {
        // The database returns rows in no fixed order. A changing system message would make every
        // request look new to a cache.
        assertThat(ClassificationPrompt.system(List.of(WATER, ROADS)))
                .isEqualTo(ClassificationPrompt.system(List.of(ROADS, WATER)))
                .contains("- Road Infrastructure Damage [ROAD_DAMAGE]: Potholes")
                .contains("- Water Supply Failure [WATER_SUPPLY_FAILURE]: No description");
    }

    @Test
    void userMessageIsOnlyTheComplaint() {
        // No label and no quotation marks: an LLM cache's safety guard requires quoted text to
        // match exactly, so quoting the complaint would stop any two complaints from matching.
        assertThat(ClassificationPrompt.user("  pothole on MG road \n")).isEqualTo("pothole on MG road");
    }

    @Test
    void codeIsFoundEvenWithTextAroundIt() {
        assertThat(ClassificationPrompt.code("[ROAD_DAMAGE]")).contains("ROAD_DAMAGE");
        assertThat(ClassificationPrompt.code("The best match is [ROAD_DAMAGE].")).contains("ROAD_DAMAGE");
    }

    @Test
    void noneOrNoCodeMeansNoCategory() {
        assertThat(ClassificationPrompt.code("[NONE]")).isEmpty();
        assertThat(ClassificationPrompt.code("road damage")).isEmpty();
        assertThat(ClassificationPrompt.code("")).isEmpty();
    }
}
