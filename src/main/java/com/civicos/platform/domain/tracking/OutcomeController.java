package com.civicos.platform.domain.tracking;

import com.civicos.platform.common.response.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Outcomes", description = "Totals from complaints people track here; no personal details")
@RestController
@RequestMapping("/api/v1/outcomes")
@RequiredArgsConstructor
public class OutcomeController {

    private final TrackedComplaintService service;

    @GetMapping
    public ApiResponse<OutcomeView> forState(@RequestParam String state, HttpServletRequest request) {
        return ApiResponse.success(service.outcomes(state), request);
    }
}
