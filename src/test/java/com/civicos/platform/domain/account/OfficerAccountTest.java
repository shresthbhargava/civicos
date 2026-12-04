package com.civicos.platform.domain.account;

import com.civicos.platform.AbstractIntegrationTest;
import com.civicos.platform.domain.account.domain.Role;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.reactive.server.WebTestClient;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class OfficerAccountTest extends AbstractIntegrationTest {

    private static final String PASSWORD = "test-only-passphrase";
    private static final String DEPARTMENT = "NTA_CENTRAL";

    @Autowired
    private WebTestClient webTestClient;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void admin_createsOfficer() {
        createOfficer(tokenFor(Role.ADMIN), officer("officer1@x.test", DEPARTMENT))
                .expectStatus().isCreated()
                .expectBody()
                .jsonPath("$.success").isEqualTo(true)
                .jsonPath("$.data.id").isNumber()
                .jsonPath("$.data.email").isEqualTo("officer1@x.test")
                .jsonPath("$.data.role").isEqualTo("OFFICER")
                .jsonPath("$.data.password").doesNotExist()
                .jsonPath("$.data.passwordHash").doesNotExist();

        assertThat(jdbcTemplate.queryForObject("""
                SELECT d.code FROM users u JOIN departments d ON d.id = u.department_id
                WHERE u.email = 'officer1@x.test'
                """, String.class)).isEqualTo(DEPARTMENT);

        webTestClient.post()
                .uri("/api/v1/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(Map.of("email", "officer1@x.test", "password", PASSWORD))
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.data.user.role").isEqualTo("OFFICER");
    }

    @Test
    void admin_unknownDepartment_isNotFound() {
        String admin = tokenFor(Role.ADMIN);

        createOfficer(admin, officer("officer2@x.test", "NO_SUCH_DEPARTMENT"))
                .expectStatus().isNotFound()
                .expectBody()
                .jsonPath("$.success").isEqualTo(false)
                .jsonPath("$.error.code").isEqualTo("DEPARTMENT_NOT_FOUND");

        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM users WHERE email = 'officer2@x.test'", Integer.class))
                .isZero();
    }

    @Test
    void admin_invalidInput_isRejected() {
        String admin = tokenFor(Role.ADMIN);

        for (Map<String, Object> body : java.util.List.<Map<String, Object>>of(
                Map.of("email", "officer3@x.test", "password", PASSWORD, "displayName", "Test Officer"),
                officer("officer3@x.test", "   "),
                officer("officer3@x.test", "a\u0000b"),
                officer("not-an-email", DEPARTMENT))) {
            createOfficer(admin, body)
                    .expectStatus().isBadRequest()
                    .expectBody()
                    .jsonPath("$.error.code").isEqualTo("VALIDATION_FAILED");
        }

        createOfficer(admin, officer("officer4@x.test", DEPARTMENT)).expectStatus().isCreated();
        createOfficer(admin, officer("OFFICER4@x.test", DEPARTMENT))
                .expectStatus().isEqualTo(409)
                .expectBody()
                .jsonPath("$.error.code").isEqualTo("EMAIL_ALREADY_REGISTERED");
    }

    @Test
    void onlyAdmins_createOfficers() {
        for (Role role : new Role[]{Role.CITIZEN, Role.OFFICER}) {
            createOfficer(tokenFor(role), officer("officer5@x.test", DEPARTMENT))
                    .expectStatus().isForbidden()
                    .expectBody()
                    .jsonPath("$.error.code").isEqualTo("FORBIDDEN");
        }
        createOfficer(null, officer("officer5@x.test", DEPARTMENT))
                .expectStatus().isUnauthorized();
    }

    @Test
    void createOfficer_requiresKnownWard() {
        String admin = tokenFor(Role.ADMIN);
        Map<String, Object> missing = new java.util.HashMap<>(officer("officer6@x.test", DEPARTMENT));
        missing.remove("wardCodes");
        Map<String, Object> empty = new java.util.HashMap<>(officer("officer6@x.test", DEPARTMENT));
        empty.put("wardCodes", java.util.List.of());
        Map<String, Object> unknown = new java.util.HashMap<>(officer("officer6@x.test", DEPARTMENT));
        unknown.put("wardCodes", java.util.List.of("DW-1", "DW-9"));

        for (Map<String, Object> body : java.util.List.of(missing, empty, unknown)) {
            createOfficer(admin, body).expectStatus().isBadRequest();
        }

        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM users WHERE email = 'officer6@x.test'", Integer.class)).isZero();
        createOfficer(admin, officer("officer6@x.test", DEPARTMENT)).expectStatus().isCreated();
        assertThat(jdbcTemplate.queryForList("""
                SELECT o.ward_code FROM officer_wards o JOIN users u ON u.id = o.officer_id
                WHERE u.email = 'officer6@x.test'
                """, String.class)).containsExactly("DW-2");
    }

    private static Map<String, Object> officer(String email, String departmentCode) {
        return Map.of("email", email, "password", PASSWORD,
                "displayName", "Test Officer", "departmentCode", departmentCode,
                "wardCodes", java.util.List.of("DW-2"));
    }

    private WebTestClient.ResponseSpec createOfficer(String token, Map<String, ?> body) {
        return webTestClient.post()
                .uri("/api/v1/admin/officers")
                .headers(headers -> {
                    if (token != null) {
                        headers.setBearerAuth(token);
                    }
                })
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(body)
                .exchange();
    }
}
