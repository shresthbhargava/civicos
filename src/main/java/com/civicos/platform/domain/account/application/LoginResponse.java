package com.civicos.platform.domain.account.application;

import java.time.Instant;

public record LoginResponse(String token, Instant expiresAt, UserResponse user) {
}
