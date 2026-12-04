package com.civicos.platform.domain.account.application;

import com.civicos.platform.domain.account.domain.Role;

public record AuthUser(Long id, String email, Role role, Long departmentId) {
}
