package com.civicos.platform.domain.report.application;

import java.time.Instant;

public record ReportEventView(
        String type,
        String fromStatus,
        String toStatus,
        String note,
        String actorLabel,
        Instant createdAt) {
}
