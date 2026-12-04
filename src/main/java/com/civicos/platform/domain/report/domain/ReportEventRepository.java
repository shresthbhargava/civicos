package com.civicos.platform.domain.report.domain;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface ReportEventRepository extends JpaRepository<ReportEvent, Long> {

    List<ReportEvent> findByReportIdOrderByIdAsc(Long reportId);
}
