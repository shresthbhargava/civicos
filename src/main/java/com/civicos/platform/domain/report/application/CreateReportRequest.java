package com.civicos.platform.domain.report.application;

public record CreateReportRequest(
        String categoryCode,
        String description,
        Double latitude,
        Double longitude,
        String addressHint) {
}
