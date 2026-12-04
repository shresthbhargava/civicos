package com.civicos.platform.domain.account;

import com.civicos.platform.AbstractIntegrationTest;
import com.civicos.platform.domain.account.application.AccountService;
import com.civicos.platform.domain.account.application.DemoAccountSeeder;
import com.civicos.platform.domain.account.application.LoginRequest;
import com.civicos.platform.domain.account.domain.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;

import static org.assertj.core.api.Assertions.assertThat;

@TestPropertySource(properties = "civicos.demo.admin-password=test-only-passphrase")
class DemoAccountSeederTest extends AbstractIntegrationTest {

    private static final String ADMIN_EMAIL = "admin@demo.civicos.test";
    private static final String PASSWORD = "test-only-passphrase";

    @Autowired
    private DemoAccountSeeder configuredSeeder;

    @Autowired
    private AccountService accountService;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void seeder_withoutPassword_createsNothing() {
        deleteAdmin();
        long users = userRepository.count();

        seed(new DemoAccountSeeder(userRepository, accountService, ""));
        seed(new DemoAccountSeeder(userRepository, accountService, "   "));

        assertThat(userRepository.count()).isEqualTo(users);
        assertThat(userRepository.findByEmail(ADMIN_EMAIL)).isEmpty();
    }

    @Test
    void seeder_runTwice_createsOneAdmin() {
        deleteAdmin();

        seed(configuredSeeder);
        seed(configuredSeeder);

        assertThat(jdbcTemplate.queryForList(
                "SELECT role || ' ' || display_name FROM users WHERE email = ?", String.class, ADMIN_EMAIL))
                .containsExactly("ADMIN Demo Admin");
        assertThat(accountService.login(new LoginRequest(ADMIN_EMAIL, PASSWORD)).user().role())
                .isEqualTo("ADMIN");
    }

    private static void seed(DemoAccountSeeder seeder) {
        seeder.run(new DefaultApplicationArguments());
    }

    private void deleteAdmin() {
        jdbcTemplate.update(
                "DELETE FROM auth_tokens WHERE user_id IN (SELECT id FROM users WHERE email = ?)", ADMIN_EMAIL);
        jdbcTemplate.update("DELETE FROM users WHERE email = ?", ADMIN_EMAIL);
    }
}
