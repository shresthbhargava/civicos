package com.civicos.platform.domain.account.application;

public record CreateOfficerRequest(String email, String password, String displayName, String departmentCode) {

    // Keeps the password out of logs
    @Override
    public String toString() {
        return "CreateOfficerRequest[email=" + email + ", password=***, displayName=" + displayName
                + ", departmentCode=" + departmentCode + "]";
    }
}
