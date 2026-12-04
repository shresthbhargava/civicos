package com.civicos.platform.domain.report.application;

public record TransitionRequest(String toStatus, Long version, String note, Long officerId) {
}
