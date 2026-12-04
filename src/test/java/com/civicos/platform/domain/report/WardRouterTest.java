package com.civicos.platform.domain.report;

import com.civicos.platform.AbstractIntegrationTest;
import com.civicos.platform.domain.account.application.AccountService;
import com.civicos.platform.domain.account.domain.Role;
import com.civicos.platform.domain.report.application.Route;
import com.civicos.platform.domain.report.application.WardRouter;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class WardRouterTest extends AbstractIntegrationTest {

    @Autowired
    private WardRouter router;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private AccountService accountService;

    private String ward(double latitude, double longitude) {
        return router.route(latitude, longitude, "ROAD_DAMAGE").map(Route::wardCode).orElse(null);
    }

    private Long departmentId(String code) {
        return jdbc.queryForObject("SELECT id FROM departments WHERE code = ?", Long.class, code);
    }

    @Test
    void eachQuadrant_findsItsWard() {
        assertThat(ward(28.65, 77.17)).isEqualTo("DW-1");
        assertThat(ward(28.65, 77.25)).isEqualTo("DW-2");
        assertThat(ward(28.58, 77.17)).isEqualTo("DW-3");
        assertThat(ward(28.58, 77.25)).isEqualTo("DW-4");
    }

    @Test
    void sharedEdgesAndCorner_takeLowestCode() {
        assertThat(ward(28.615, 77.17)).isEqualTo("DW-1");
        assertThat(ward(28.65, 77.21)).isEqualTo("DW-1");
        assertThat(ward(28.615, 77.21)).isEqualTo("DW-1");
        assertThat(ward(28.615, 77.25)).isEqualTo("DW-2");
    }

    @Test
    void outerEdge_isInside_justBeyondIsNot() {
        assertThat(ward(28.68, 77.17)).isEqualTo("DW-1");
        assertThat(ward(28.6801, 77.17)).isNull();
        assertThat(ward(77.17, 28.65)).isNull();
    }

    @Test
    void everyCategory_routesAsListed() {
        Map<String, String> expected = Map.of(
                "ROAD_DAMAGE", "DEMO_ROADS",
                "GARBAGE", "DEMO_SANITATION",
                "WATER_SUPPLY", "DEMO_WATER",
                "DRAINAGE", "DEMO_DRAINAGE",
                "STREETLIGHT", "DEMO_LIGHTING");
        for (double[] point : new double[][]{{28.65, 77.17}, {28.65, 77.25}, {28.58, 77.17}, {28.58, 77.25}}) {
            expected.forEach((category, department) -> assertThat(
                    router.route(point[0], point[1], category).orElseThrow().departmentId())
                    .as(category).isEqualTo(departmentId(department)));
            Route other = router.route(point[0], point[1], "OTHER_INFRASTRUCTURE").orElseThrow();
            assertThat(other.wardCode()).isNotNull();
            assertThat(other.wardName()).startsWith("Demo Ward ");
            assertThat(other.departmentId()).isNull();
            assertThat(other.suggestedOfficerId()).isNull();
        }
    }

    @Test
    void suggestedOfficer_needsDepartmentAndWard() {
        Long water = departmentId("DEMO_WATER");
        assertThat(router.suggestedOfficer(water, "DW-2")).isNull();

        Long first = officer(water);
        Long second = officer(water);
        jdbc.update("INSERT INTO officer_wards (officer_id, ward_code) VALUES (?, 'DW-2')", second);
        jdbc.update("INSERT INTO officer_wards (officer_id, ward_code) VALUES (?, 'DW-2')", first);

        assertThat(router.suggestedOfficer(water, "DW-2")).isEqualTo(first);
        assertThat(router.suggestedOfficer(water, "DW-3")).isNull();
        assertThat(router.suggestedOfficer(departmentId("DEMO_ROADS"), "DW-2")).isNotEqualTo(first);
        assertThat(router.suggestedOfficer(null, "DW-2")).isNull();
        assertThat(router.route(28.65, 77.25, "WATER_SUPPLY").orElseThrow().suggestedOfficerId())
                .isEqualTo(first);
    }

    @Test
    void wards_haveOutlines() {
        assertThat(router.wards()).hasSize(4)
                .allSatisfy(ward -> assertThat(ward.geoJson()).contains("Polygon"));
    }

    private Long officer(Long departmentId) {
        return accountService.create("o-" + UUID.randomUUID() + "@x.test", "test-only-passphrase",
                "Officer", Role.OFFICER, departmentId).id();
    }
}
