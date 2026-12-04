package com.civicos.platform.domain.report.application;

import java.util.List;

public record ReportDetail(
        ReportSummary summary,
        String description,
        double latitude,
        double longitude,
        String addressHint,
        long version,
        String handlerLabel,
        String assignedOfficerName,
        Long assignedOfficerId,
        Long suggestedOfficerId,
        List<ReportEventView> history) {
}
