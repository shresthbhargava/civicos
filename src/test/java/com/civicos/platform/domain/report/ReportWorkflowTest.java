package com.civicos.platform.domain.report;

import com.civicos.platform.domain.report.domain.ReportStatus;
import com.civicos.platform.domain.report.domain.ReportWorkflow;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class ReportWorkflowTest {

    @Test
    void everyPair() {
        Set<String> allowed = new HashSet<>();
        for (ReportStatus from : ReportStatus.values()) {
            for (ReportStatus to : ReportStatus.values()) {
                if (ReportWorkflow.allows(from, to)) {
                    allowed.add(from + ">" + to);
                }
            }
        }
        assertThat(allowed).containsExactlyInAnyOrder(
                "SUBMITTED>ACKNOWLEDGED",
                "ACKNOWLEDGED>ASSIGNED",
                "ASSIGNED>IN_PROGRESS",
                "IN_PROGRESS>RESOLVED",
                "SUBMITTED>REJECTED",
                "ACKNOWLEDGED>REJECTED",
                "ASSIGNED>REJECTED",
                "IN_PROGRESS>REJECTED");
    }
}
