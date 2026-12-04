package com.civicos.platform.domain.account.application;

public record LoginRequest(String email, String password) {

    // Keeps the password out of logs
    @Override
    public String toString() {
        return "LoginRequest[email=" + email + ", password=***]";
    }
}
