package com.civicos.platform.domain.report.api;

import com.civicos.platform.common.response.ApiResponse;
import com.civicos.platform.domain.account.application.AuthUser;
import com.civicos.platform.domain.report.application.*;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@Tag(name = "Staff reports", description = "Officer and admin work queue")
@RestController
@RequestMapping("/api/v1/staff/reports")
@RequiredArgsConstructor
public class StaffReportController {

    private final StaffReportService staffReportService;

    @GetMapping
    public ApiResponse<ReportPage> queue(
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "false") boolean unrouted,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size,
            @AuthenticationPrincipal AuthUser user,
            HttpServletRequest request) {
        return ApiResponse.success(staffReportService.queue(user, status, unrouted, page, size), request);
    }

    @PostMapping("/{trackingId}/transitions")
    public ApiResponse<ReportDetail> transition(
            @PathVariable String trackingId,
            @RequestBody TransitionRequest body,
            @AuthenticationPrincipal AuthUser user,
            HttpServletRequest request) {
        return ApiResponse.success(staffReportService.transition(trackingId, body, user), request);
    }
}
