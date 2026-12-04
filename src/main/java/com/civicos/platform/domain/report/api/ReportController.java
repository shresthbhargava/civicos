package com.civicos.platform.domain.report.api;

import com.civicos.platform.common.response.ApiResponse;
import com.civicos.platform.domain.account.application.AuthUser;
import com.civicos.platform.domain.report.application.CategoryOption;
import com.civicos.platform.domain.report.application.CreateReportRequest;
import com.civicos.platform.domain.report.application.ReportDetail;
import com.civicos.platform.domain.report.application.ReportPage;
import com.civicos.platform.domain.report.application.ReportService;
import com.civicos.platform.domain.report.application.WardView;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@Tag(name = "Reports", description = "File and follow reports of local problems (demonstration)")
@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class ReportController {

    private final ReportService reportService;

    @GetMapping("/report-categories")
    public ApiResponse<List<CategoryOption>> categories(HttpServletRequest request) {
        return ApiResponse.success(reportService.categories(), request);
    }

    @GetMapping("/wards")
    public ApiResponse<List<WardView>> wards(HttpServletRequest request) {
        return ApiResponse.success(reportService.wards(), request);
    }

    @PostMapping("/reports")
    public ResponseEntity<ApiResponse<ReportDetail>> file(
            @RequestBody CreateReportRequest body,
            @RequestHeader("Idempotency-Key") UUID idempotencyKey,
            @AuthenticationPrincipal AuthUser user,
            HttpServletRequest request) {
        ReportService.Filed filed = reportService.file(body, idempotencyKey, user);
        return ResponseEntity.status(filed.created() ? HttpStatus.CREATED : HttpStatus.OK)
                .body(ApiResponse.success(filed.report(), request));
    }

    @GetMapping("/reports/mine")
    public ApiResponse<ReportPage> mine(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size,
            @AuthenticationPrincipal AuthUser user,
            HttpServletRequest request) {
        return ApiResponse.success(reportService.mine(user, page, size), request);
    }

    @GetMapping("/reports/{trackingId}")
    public ApiResponse<ReportDetail> view(
            @PathVariable String trackingId,
            @AuthenticationPrincipal AuthUser user,
            HttpServletRequest request) {
        return ApiResponse.success(reportService.view(trackingId, user), request);
    }
}
