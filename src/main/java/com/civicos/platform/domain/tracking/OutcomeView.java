package com.civicos.platform.domain.tracking;

/**
 * Totals for one state from complaints people track here. Counts are left out below {@code minimum}
 * complaints, and the median below {@code minimum} resolved, so no total describes one person's complaint.
 */
public record OutcomeView(String state, Integer tracked, Integer resolved, Integer medianDays, int minimum) {
}
