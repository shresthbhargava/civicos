package com.civicos.platform.domain.account.application;

import java.util.List;

public record CreateOfficerRequest(String email, String password, String displayName, String departmentCode,
                                   List<String> wardCodes) {

    // Keeps the password out of logs
    @Override
    public String toString() {
        return "CreateOfficerRequest[email=" + email + ", password=***, displayName=" + displayName
                + ", departmentCode=" + departmentCode + ", wardCodes=" + wardCodes + "]";
    }
}
