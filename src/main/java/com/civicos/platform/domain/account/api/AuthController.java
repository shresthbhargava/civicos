package com.civicos.platform.domain.account.api;

import com.civicos.platform.common.response.ApiResponse;
import com.civicos.platform.common.security.TokenAuthenticationFilter;
import com.civicos.platform.domain.account.application.AccountService;
import com.civicos.platform.domain.account.application.AuthUser;
import com.civicos.platform.domain.account.application.LoginRequest;
import com.civicos.platform.domain.account.application.LoginResponse;
import com.civicos.platform.domain.account.application.RegisterRequest;
import com.civicos.platform.domain.account.application.UserResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@Tag(name = "Accounts", description = "Register, sign in and sign out")
@RestController
@RequestMapping("/api/v1/auth")
@RequiredArgsConstructor
public class AuthController {

    private final AccountService accountService;

    @Operation(summary = "Register a citizen account",
            description = "Creates an account with the CITIZEN role. Any role in the request is ignored.")
    @PostMapping("/register")
    public ResponseEntity<ApiResponse<UserResponse>> register(
            @RequestBody RegisterRequest request,
            HttpServletRequest httpRequest) {

        UserResponse response = accountService.register(request);
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.success(response, httpRequest));
    }

    @Operation(summary = "Sign in",
            description = "Returns a bearer token that expires. Only its hash is stored.")
    @PostMapping("/login")
    public ResponseEntity<ApiResponse<LoginResponse>> login(
            @RequestBody LoginRequest request,
            HttpServletRequest httpRequest) {

        LoginResponse response = accountService.login(request);
        return ResponseEntity.ok(ApiResponse.success(response, httpRequest));
    }

    @Operation(summary = "Get the signed-in user")
    @GetMapping("/me")
    public ResponseEntity<ApiResponse<UserResponse>> me(
            @AuthenticationPrincipal AuthUser user,
            HttpServletRequest httpRequest) {

        return ResponseEntity.ok(ApiResponse.success(accountService.get(user.id()), httpRequest));
    }

    @Operation(summary = "Sign out", description = "Revokes the token used for this request.")
    @PostMapping("/logout")
    public ResponseEntity<Void> logout(HttpServletRequest httpRequest) {
        TokenAuthenticationFilter.bearerToken(httpRequest).ifPresent(accountService::logout);
        return ResponseEntity.noContent().build();
    }
}
