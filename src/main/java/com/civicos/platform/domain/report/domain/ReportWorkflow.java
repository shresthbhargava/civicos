package com.civicos.platform.domain.report.domain;

import java.util.Map;
import java.util.Set;

import static com.civicos.platform.domain.report.domain.ReportStatus.*;

/** Which status may follow which. Who may make the change is decided by the service. */
public final class ReportWorkflow {

    private static final Map<ReportStatus, Set<ReportStatus>> NEXT = Map.of(
            SUBMITTED, Set.of(ACKNOWLEDGED, REJECTED),
            ACKNOWLEDGED, Set.of(ASSIGNED, REJECTED),
            ASSIGNED, Set.of(IN_PROGRESS, REJECTED),
            IN_PROGRESS, Set.of(RESOLVED, REJECTED),
            RESOLVED, Set.of(),
            REJECTED, Set.of());

    private ReportWorkflow() {
    }

    public static boolean allows(ReportStatus from, ReportStatus to) {
        return NEXT.get(from).contains(to);
    }
}
