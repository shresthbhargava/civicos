package com.civicos.platform.domain.account.api;

import com.civicos.platform.common.response.ApiResponse;
import com.civicos.platform.domain.account.application.AccountService;
import com.civicos.platform.domain.account.application.CreateOfficerRequest;
import com.civicos.platform.domain.account.application.UserResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

// SecurityConfig restricts /api/v1/admin/** to the ADMIN role
@Tag(name = "Account administration", description = "Admin-only account management")
@RestController
@RequestMapping("/api/v1/admin")
@RequiredArgsConstructor
public class AdminAccountController {

    private final AccountService accountService;

    @Operation(summary = "Create an officer account",
            description = "Creates an account with the OFFICER role in the given department.")
    @PostMapping("/officers")
    public ResponseEntity<ApiResponse<UserResponse>> createOfficer(
            @RequestBody CreateOfficerRequest request,
            HttpServletRequest httpRequest) {

        UserResponse response = accountService.createOfficer(request);
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.success(response, httpRequest));
    }
}
