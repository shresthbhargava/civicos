package com.civicos.platform.domain.account.application;

import java.time.Instant;

public record LoginResponse(String token, Instant expiresAt, UserResponse user) {

    // Keeps the token out of logs
    @Override
    public String toString() {
        return "LoginResponse[token=***, expiresAt=" + expiresAt + ", user=" + user + "]";
    }
}
