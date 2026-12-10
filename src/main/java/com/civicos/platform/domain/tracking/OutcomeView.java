package com.civicos.platform.domain.tracking;

/**
 * Totals for one state from complaints people track here. Everything is left out until {@code minimum} different
 * people track there, and the resolved count and median until {@code minimum} different people have resolved one,
 * so no total describes one person's complaint.
 */
public record OutcomeView(String state, Integer tracked, Integer resolved, Integer medianDays, int minimum) {
}
