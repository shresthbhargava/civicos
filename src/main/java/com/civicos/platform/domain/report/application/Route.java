package com.civicos.platform.domain.report.application;

/** Where a point and category lead. Department and officer are null when no rule or officer matches. */
public record Route(String wardCode, String wardName, Long departmentId, Long suggestedOfficerId) {
}
