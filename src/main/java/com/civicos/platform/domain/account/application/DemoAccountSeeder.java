package com.civicos.platform.domain.account.application;

import com.civicos.platform.common.exception.CivicOSException;
import com.civicos.platform.common.exception.ErrorCode;
import com.civicos.platform.domain.account.domain.Role;
import com.civicos.platform.domain.account.domain.UserRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/**
 * Creates the demonstration admin at startup when a password for it is configured.
 * An existing account is left as it is.
 */
@Slf4j
@Component
public class DemoAccountSeeder implements ApplicationRunner {

    private static final String ADMIN_EMAIL = "admin@demo.civicos.test";
    private static final String ADMIN_NAME = "Demo Admin";

    private final UserRepository userRepository;
    private final AccountService accountService;
    private final String adminPassword;

    public DemoAccountSeeder(UserRepository userRepository,
                             AccountService accountService,
                             @Value("${civicos.demo.admin-password:}") String adminPassword) {
        this.userRepository = userRepository;
        this.accountService = accountService;
        this.adminPassword = adminPassword;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (adminPassword.isBlank()) {
            return;
        }
        userRepository.findByEmail(ADMIN_EMAIL).ifPresentOrElse(
                existing -> {
                    // Someone may have registered the address first; they are never promoted
                    if (existing.getRole() != Role.ADMIN) {
                        log.warn("Demo admin not created: its email belongs to a {} account", existing.getRole());
                    }
                },
                this::createAdmin);
    }

    private void createAdmin() {
        try {
            accountService.create(ADMIN_EMAIL, adminPassword, ADMIN_NAME, Role.ADMIN, null);
        } catch (CivicOSException e) {
            // Another instance starting at the same time may have created it
            if (e.getErrorCode() != ErrorCode.EMAIL_ALREADY_REGISTERED) {
                throw e;
            }
        }
    }
}
