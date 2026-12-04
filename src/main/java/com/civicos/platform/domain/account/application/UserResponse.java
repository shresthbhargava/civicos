package com.civicos.platform.domain.account.application;

import com.civicos.platform.domain.account.domain.User;

public record UserResponse(Long id, String email, String displayName, String role) {

    public static UserResponse from(User user) {
        return new UserResponse(user.getId(), user.getEmail(), user.getDisplayName(), user.getRole().name());
    }
}
