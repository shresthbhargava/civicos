package com.civicos.platform.domain.tracking;

import com.civicos.platform.common.response.ApiResponse;
import com.civicos.platform.domain.account.application.AuthUser;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@Tag(name = "My complaints", description = "A signed-in citizen's own record of complaints made elsewhere")
@RestController
@RequestMapping("/api/v1/my/complaints")
@RequiredArgsConstructor
public class TrackedComplaintController {

    private final TrackedComplaintService service;

    @GetMapping
    public ApiResponse<List<TrackedComplaintView>> list(@AuthenticationPrincipal AuthUser user,
                                                        HttpServletRequest request) {
        return ApiResponse.success(service.list(user.id()), request);
    }

    @PostMapping
    public ResponseEntity<ApiResponse<TrackedComplaintView>> add(
            @RequestBody TrackedComplaintRequest body,
            @AuthenticationPrincipal AuthUser user,
            HttpServletRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.success(service.add(user.id(), body), request));
    }

    @PatchMapping("/{id}")
    public ApiResponse<TrackedComplaintView> resolve(@PathVariable Long id,
                                                     @RequestBody TrackedComplaintResolution body,
                                                     @AuthenticationPrincipal AuthUser user,
                                                     HttpServletRequest request) {
        return ApiResponse.success(service.resolve(user.id(), id, body), request);
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> remove(@PathVariable Long id, @AuthenticationPrincipal AuthUser user) {
        service.remove(user.id(), id);
        return ResponseEntity.noContent().build();
    }
}
