package com.civicos.platform.domain.official.api;

import com.civicos.platform.AbstractIntegrationTest;
import com.civicos.platform.domain.incident.application.IncidentSearchResponse;
import com.civicos.platform.domain.official.application.OfficialResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cache.CacheManager;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.reactive.server.WebTestClient;

import java.util.ArrayList;
import java.util.List;


class OfficialControllerTest extends AbstractIntegrationTest {

    private static final String OFFICIALS = "/api/v1/departments/NTA_CENTRAL/officials";
    private static final String SEARCH = "/api/v1/incidents/search?query=exam+leak";
    private static final String SEARCH_OFFICIALS = "$.data.matches[0].responsibleDepartment.currentOfficials";

    @Autowired
    private WebTestClient webTestClient;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private CacheManager cacheManager;

    @BeforeEach
    void clearCaches() {
        cacheManager.getCacheNames().forEach(name -> cacheManager.getCache(name).clear());
    }

    @Test
    @DisplayName("Unverified officials are hidden from current, history and search results")
    void getOfficials_unverified_areHidden() {
        expectEmpty(OFFICIALS, "$.data");
        expectEmpty(OFFICIALS + "/history", "$.data");
        expectEmpty(SEARCH, SEARCH_OFFICIALS);
    }

    @Test
    @DisplayName("Verified officials are shown in current, history and search results")
    void getOfficials_verified_areShown() {
        setVerified(true);
        try {
            clearCaches();
            expectOneOfficial(OFFICIALS, "$.data");
            expectOneOfficial(OFFICIALS + "/history", "$.data");
            expectOneOfficial(SEARCH, SEARCH_OFFICIALS);
            expectEmpty(OFFICIALS + "?asOf=2023-01-01", "$.data");
        } finally {
            setVerified(false);
            clearCaches();
        }
    }

    @Test
    @DisplayName("Entries cached before the verified filter existed are never served")
    void cachedValuesFromBeforeTheFilter_areNotServed() {
        Long departmentId = jdbcTemplate.queryForObject(
                "SELECT id FROM departments WHERE code = 'NTA_CENTRAL'", Long.class);
        List<OfficialResponse> stale = new ArrayList<>();
        stale.add(OfficialResponse.builder().fullName("Stale Test Officer").postingTitle("Test Post").build());

        // The cache names and keys the previous release wrote to Redis
        cacheManager.getCache("current-officials").put(departmentId, stale);
        cacheManager.getCache("search-results").put("exam leak-null-null", IncidentSearchResponse.builder()
                .query("stale")
                .matchType("KEYWORD")
                .matches(new ArrayList<>())
                .build());

        webTestClient.get().uri(SEARCH)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.data.query").isEqualTo("exam leak")
                .jsonPath(SEARCH_OFFICIALS).isEmpty();
    }

    @Test
    @DisplayName("Point-in-time query before posting start returns empty list")
    void getOfficials_asOfBeforePostingStart_returnsEmpty() {
        expectEmpty(OFFICIALS + "?asOf=2023-01-01", "$.data");
    }

    @Test
    @DisplayName("Unknown department code returns 404")
    void getOfficials_unknownDepartment_returnsNotFound() {
        webTestClient
                .get()
                .uri("/api/v1/departments/FAKE_DEPT/officials")
                .exchange()
                .expectStatus().isNotFound();
    }

    private void setVerified(boolean verified) {
        jdbcTemplate.update("UPDATE officials SET verified = ? WHERE officer_code = 'OFF_NTA_DG_001'", verified);
    }

    private void expectEmpty(String uri, String path) {
        webTestClient.get().uri(uri)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.success").isEqualTo(true)
                .jsonPath(path).isEmpty();
    }

    private void expectOneOfficial(String uri, String path) {
        webTestClient.get().uri(uri)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath(path + ".length()").isEqualTo(1)
                .jsonPath(path + "[0].postingTitle").isEqualTo("Director General")
                // Name and post only: no personal contact details
                .jsonPath(path + "[0].contactEmail").doesNotExist();
    }
}
