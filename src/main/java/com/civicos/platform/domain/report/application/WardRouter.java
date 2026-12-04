package com.civicos.platform.domain.report.application;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Optional;

/** Finds the demonstration ward containing a point, and who handles a category there. */
@Component
@RequiredArgsConstructor
public class WardRouter {

    private final JdbcTemplate jdbc;

    private record Match(String code, String name, Long departmentId) {
    }

    /** Empty when the point is outside every ward. A point on a shared edge takes the lowest ward code. */
    public Optional<Route> route(double latitude, double longitude, String categoryCode) {
        // PostGIS points are longitude first
        return jdbc.query("""
                        SELECT w.code, w.name, r.department_id
                        FROM wards w
                        LEFT JOIN routing_rules r ON r.ward_code = w.code AND r.category_code = ?
                        WHERE ST_Covers(w.boundary, ST_SetSRID(ST_MakePoint(?, ?), 4326))
                        ORDER BY w.code
                        LIMIT 1
                        """,
                (row, i) -> new Match(row.getString(1), row.getString(2), row.getObject(3, Long.class)),
                categoryCode, longitude, latitude)
                .stream()
                .findFirst()
                .map(match -> new Route(match.code(), match.name(), match.departmentId(),
                        suggestedOfficer(match.departmentId(), match.code())));
    }

    /** The longest-standing officer of that department who covers the ward, or null. */
    public Long suggestedOfficer(Long departmentId, String wardCode) {
        if (departmentId == null || wardCode == null) {
            return null;
        }
        return jdbc.queryForList("""
                        SELECT u.id FROM users u
                        JOIN officer_wards o ON o.officer_id = u.id
                        WHERE u.role = 'OFFICER' AND u.department_id = ? AND o.ward_code = ?
                        ORDER BY u.id
                        LIMIT 1
                        """, Long.class, departmentId, wardCode)
                .stream()
                .findFirst()
                .orElse(null);
    }

    public List<WardView> wards() {
        return jdbc.query("SELECT code, name, ST_AsGeoJSON(boundary) FROM wards ORDER BY code",
                (row, i) -> new WardView(row.getString(1), row.getString(2), row.getString(3)));
    }
}
