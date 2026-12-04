package com.civicos.platform.domain.account.application;

import com.civicos.platform.common.exception.CivicOSException;
import com.civicos.platform.common.exception.ErrorCode;
import com.civicos.platform.domain.account.domain.OfficerWards;
import com.civicos.platform.domain.account.domain.Role;
import com.civicos.platform.domain.account.domain.UserRepository;
import com.civicos.platform.domain.department.domain.DepartmentRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/**
 * Creates the demonstration admin and officer at startup, each only when a password for it is
 * configured. An existing account is left as it is.
 */
@Slf4j
@Component
public class DemoAccountSeeder implements ApplicationRunner {

    private static final String ADMIN_EMAIL = "admin@demo.civicos.test";
    private static final String OFFICER_EMAIL = "officer@demo.civicos.test";
    private static final String OFFICER_DEPARTMENT = "DEMO_ROADS";

    private final UserRepository userRepository;
    private final AccountService accountService;
    private final DepartmentRepository departmentRepository;
    private final OfficerWards officerWards;
    private final String adminPassword;
    private final String officerPassword;

    public DemoAccountSeeder(UserRepository userRepository,
                             AccountService accountService,
                             DepartmentRepository departmentRepository,
                             OfficerWards officerWards,
                             @Value("${civicos.demo.admin-password:}") String adminPassword,
                             @Value("${civicos.demo.officer-password:}") String officerPassword) {
        this.userRepository = userRepository;
        this.accountService = accountService;
        this.departmentRepository = departmentRepository;
        this.officerWards = officerWards;
        this.adminPassword = adminPassword;
        this.officerPassword = officerPassword;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (!adminPassword.isBlank()) {
            seed(ADMIN_EMAIL, adminPassword, "Demo Admin", Role.ADMIN, null);
        }
        if (!officerPassword.isBlank()) {
            Long departmentId = departmentRepository.findByCode(OFFICER_DEPARTMENT)
                    .orElseThrow(() -> new IllegalStateException("Missing department " + OFFICER_DEPARTMENT))
                    .getId();
            seed(OFFICER_EMAIL, officerPassword, "Demo Officer", Role.OFFICER, departmentId);
            giveAllWardsIfNone();
        }
    }

    private void giveAllWardsIfNone() {
        userRepository.findByEmail(OFFICER_EMAIL)
                .filter(user -> user.getRole() == Role.OFFICER)
                .filter(user -> officerWards.of(user.getId()).isEmpty())
                .ifPresent(user -> officerWards.replace(user.getId(), officerWards.allCodes()));
    }

    private void seed(String email, String password, String name, Role role, Long departmentId) {
        userRepository.findByEmail(email).ifPresentOrElse(
                existing -> {
                    // Someone may have registered the address first; they are never promoted
                    if (existing.getRole() != role) {
                        log.warn("Demo {} not created: its email belongs to a {} account", role, existing.getRole());
                    }
                },
                () -> create(email, password, name, role, departmentId));
    }

    private void create(String email, String password, String name, Role role, Long departmentId) {
        try {
            accountService.create(email, password, name, role, departmentId);
        } catch (CivicOSException e) {
            // Another instance starting at the same time may have created it
            if (e.getErrorCode() != ErrorCode.EMAIL_ALREADY_REGISTERED) {
                throw e;
            }
        }
    }
}
