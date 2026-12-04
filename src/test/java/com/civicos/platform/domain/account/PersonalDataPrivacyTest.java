package com.civicos.platform.domain.account;

import com.civicos.platform.AbstractIntegrationTest;
import com.civicos.platform.common.exception.CivicOSException;
import com.civicos.platform.domain.account.application.AccountService;
import com.civicos.platform.domain.account.application.LoginRequest;
import com.civicos.platform.domain.account.application.LoginResponse;
import com.civicos.platform.domain.account.application.RegisterRequest;
import com.civicos.platform.domain.account.domain.Role;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@ExtendWith(OutputCaptureExtension.class)
class PersonalDataPrivacyTest extends AbstractIntegrationTest {

    @Autowired
    private AccountService accountService;

    @Test
    void duplicateRegistration_doesNotLogTheEmail(CapturedOutput output) {
        String email = "private-person@x.test";
        accountService.create(email, "test-only-passphrase", "Test User", Role.CITIZEN, null);

        assertThatThrownBy(() ->
                accountService.create(email, "test-only-passphrase", "Test User", Role.CITIZEN, null))
                .isInstanceOf(CivicOSException.class);

        assertThat(output.getAll()).doesNotContain(email);
    }

    @Test
    void toString_masksPasswordsAndTokens() {
        assertThat(new RegisterRequest("a@x.test", "secret-passphrase", "Test User").toString())
                .doesNotContain("secret-passphrase");
        assertThat(new LoginRequest("a@x.test", "secret-passphrase").toString())
                .doesNotContain("secret-passphrase");
        assertThat(new LoginResponse("secret-token", Instant.now(), null).toString())
                .doesNotContain("secret-token");
    }
}
