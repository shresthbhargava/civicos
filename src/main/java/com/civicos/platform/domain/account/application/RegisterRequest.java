package com.civicos.platform.domain.account.application;

public record RegisterRequest(String email, String password, String displayName) {

    // Keeps the password out of logs
    @Override
    public String toString() {
        return "RegisterRequest[email=" + email + ", password=***, displayName=" + displayName + "]";
    }
}
