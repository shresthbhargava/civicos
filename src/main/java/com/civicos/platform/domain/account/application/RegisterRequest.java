package com.civicos.platform.domain.account.application;

public record RegisterRequest(String email, String password, String displayName) {
}
