package com.civicos.platform.domain.account;

import com.civicos.platform.AbstractIntegrationTest;
import com.civicos.platform.domain.account.application.AccountService;
import com.civicos.platform.domain.account.application.DemoAccountSeeder;
import com.civicos.platform.domain.account.application.LoginRequest;
import com.civicos.platform.domain.account.domain.OfficerWards;
import com.civicos.platform.domain.account.domain.Role;
import com.civicos.platform.domain.account.domain.UserRepository;
import com.civicos.platform.domain.department.domain.DepartmentRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;

import static org.assertj.core.api.Assertions.assertThat;

@TestPropertySource(properties = {
        "civicos.demo.admin-password=test-only-passphrase",
        "civicos.demo.officer-password=test-only-passphrase"})
class DemoAccountSeederTest extends AbstractIntegrationTest {

    private static final String ADMIN_EMAIL = "admin@demo.civicos.test";
    private static final String OFFICER_EMAIL = "officer@demo.civicos.test";
    private static final String PASSWORD = "test-only-passphrase";

    @Autowired
    private DemoAccountSeeder configuredSeeder;

    @Autowired
    private AccountService accountService;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private DepartmentRepository departmentRepository;

    @Autowired
    private OfficerWards officerWards;

    @Test
    void seeder_withoutPassword_createsNothing() {
        deleteAdmin();
        delete(OFFICER_EMAIL);
        long users = userRepository.count();

        seed(new DemoAccountSeeder(userRepository, accountService, departmentRepository, officerWards, "", ""));
        seed(new DemoAccountSeeder(userRepository, accountService, departmentRepository, officerWards, "   ", "   "));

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

    @Test
    void seeder_createsOfficerInRoads() {
        delete(OFFICER_EMAIL);

        seed(configuredSeeder);
        seed(configuredSeeder);

        assertThat(jdbcTemplate.queryForList("""
                SELECT u.role || ' ' || u.display_name || ' ' || d.code
                FROM users u JOIN departments d ON d.id = u.department_id WHERE u.email = ?
                """, String.class, OFFICER_EMAIL))
                .containsExactly("OFFICER Demo Officer DEMO_ROADS");
    }

    @Test
    void seeder_withoutOfficerPassword_createsNoOfficer() {
        delete(OFFICER_EMAIL);

        seed(new DemoAccountSeeder(userRepository, accountService, departmentRepository, officerWards, PASSWORD, ""));

        assertThat(userRepository.findByEmail(OFFICER_EMAIL)).isEmpty();
    }

    @Test
    void seeder_existingCitizen_isNotPromoted() {
        deleteAdmin();
        accountService.create(ADMIN_EMAIL, PASSWORD, "Squatter", Role.CITIZEN, null);

        seed(configuredSeeder);

        assertThat(userRepository.findByEmail(ADMIN_EMAIL).orElseThrow().getRole()).isEqualTo(Role.CITIZEN);
        deleteAdmin();
    }

    @Test
    void demoOfficer_getsAllWards() {
        delete(OFFICER_EMAIL);
        seed(configuredSeeder);
        Long id = userRepository.findByEmail(OFFICER_EMAIL).orElseThrow().getId();
        assertThat(officerWards.of(id)).containsExactlyInAnyOrder("DW-1", "DW-2", "DW-3", "DW-4");

        // An account made before wards existed, or left without any
        officerWards.replace(id, java.util.List.of());
        seed(configuredSeeder);

        assertThat(officerWards.of(id)).hasSize(4);
    }

    private static void seed(DemoAccountSeeder seeder) {
        seeder.run(new DefaultApplicationArguments());
    }

    private void deleteAdmin() {
        delete(ADMIN_EMAIL);
    }

    private void delete(String email) {
        jdbcTemplate.update(
                "DELETE FROM auth_tokens WHERE user_id IN (SELECT id FROM users WHERE email = ?)", email);
        jdbcTemplate.update("DELETE FROM users WHERE email = ?", email);
    }
}
