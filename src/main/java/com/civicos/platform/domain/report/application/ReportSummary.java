package com.civicos.platform.domain.report.application;

import java.time.Instant;

public record ReportSummary(
        String trackingId,
        String categoryName,
        String status,
        String departmentCode,
        String departmentName,
        String wardCode,
        String wardName,
        Instant createdAt,
        Instant updatedAt) {
}
