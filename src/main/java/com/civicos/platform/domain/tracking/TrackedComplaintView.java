package com.civicos.platform.domain.tracking;

import java.time.LocalDate;

public record TrackedComplaintView(Long id, String state, String problem, String body, String reference,
                                   LocalDate filedOn, Integer limitHours,
                                   LocalDate resolvedOn) {

    static TrackedComplaintView of(TrackedComplaint c) {
        return new TrackedComplaintView(c.getId(), c.getState(), c.getProblem(), c.getBody(), c.getReference(),
                c.getFiledOn(), c.getLimitHours(), c.getResolvedOn());
    }
}
