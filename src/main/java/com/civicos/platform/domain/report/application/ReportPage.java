package com.civicos.platform.domain.report.application;

import java.util.List;

public record ReportPage(List<ReportSummary> items, int page, int size, long totalItems) {
}
