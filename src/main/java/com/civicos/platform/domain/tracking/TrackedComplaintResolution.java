package com.civicos.platform.domain.tracking;

import java.time.LocalDate;

/** The date a complaint was resolved, or null to mark it open again. */
public record TrackedComplaintResolution(LocalDate resolvedOn) {
}
