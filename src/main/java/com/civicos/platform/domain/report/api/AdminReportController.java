package com.civicos.platform.domain.report.api;

import com.civicos.platform.common.response.ApiResponse;
import com.civicos.platform.domain.account.application.AuthUser;
import com.civicos.platform.domain.report.application.*;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@Tag(name = "Report administration", description = "Triage and reassignment")
@RestController
@RequestMapping("/api/v1/admin")
@RequiredArgsConstructor
public class AdminReportController {

    private final StaffReportService staffReportService;

    @PutMapping("/reports/{trackingId}/department")
    public ApiResponse<ReportDetail> setDepartment(
            @PathVariable String trackingId,
            @RequestBody SetDepartmentRequest body,
            @AuthenticationPrincipal AuthUser user,
            HttpServletRequest request) {
        return ApiResponse.success(staffReportService.setDepartment(trackingId, body, user), request);
    }

    @PostMapping("/reports/{trackingId}/reassign")
    public ApiResponse<ReportDetail> reassign(
            @PathVariable String trackingId,
            @RequestBody ReassignRequest body,
            @AuthenticationPrincipal AuthUser user,
            HttpServletRequest request) {
        return ApiResponse.success(staffReportService.reassign(trackingId, body, user), request);
    }

    @GetMapping("/officers")
    public ApiResponse<List<OfficerOption>> officers(
            @RequestParam String departmentCode,
            @RequestParam(required = false) String wardCode,
            HttpServletRequest request) {
        return ApiResponse.success(staffReportService.officers(departmentCode, wardCode), request);
    }

    @GetMapping("/demo-departments")
    public ApiResponse<List<DepartmentOption>> demoDepartments(HttpServletRequest request) {
        return ApiResponse.success(staffReportService.demoDepartments(), request);
    }
}
