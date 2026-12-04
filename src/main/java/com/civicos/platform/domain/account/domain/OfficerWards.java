package com.civicos.platform.domain.account.domain;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.HashSet;
import java.util.Set;

/** Which demonstration wards each officer covers. An officer with none can see no report. */
@Component
@RequiredArgsConstructor
public class OfficerWards {

    private final JdbcTemplate jdbc;

    public Set<String> of(Long officerId) {
        return new HashSet<>(jdbc.queryForList(
                "SELECT ward_code FROM officer_wards WHERE officer_id = ?", String.class, officerId));
    }

    public Set<String> allCodes() {
        return new HashSet<>(jdbc.queryForList("SELECT code FROM wards", String.class));
    }

    @Transactional
    public void replace(Long officerId, Collection<String> wardCodes) {
        jdbc.update("DELETE FROM officer_wards WHERE officer_id = ?", officerId);
        for (String code : new HashSet<>(wardCodes)) {
            jdbc.update("INSERT INTO officer_wards (officer_id, ward_code) VALUES (?, ?)", officerId, code);
        }
    }
}
