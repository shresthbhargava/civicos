package com.civicos.platform.domain.report.application;

import java.time.Instant;

public record ReportSummary(
        String trackingId,
        String categoryName,
        String status,
        String departmentCode,
        String departmentName,
        Instant createdAt,
        Instant updatedAt) {
}
