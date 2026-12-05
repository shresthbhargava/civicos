package com.civicos.platform.domain.tracking;

import java.time.LocalDate;

public record TrackedComplaintRequest(String state, String problem, String body, String reference,
                                      LocalDate filedOn, Integer limitHours) {
}
