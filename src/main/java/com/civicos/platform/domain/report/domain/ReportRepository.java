package com.civicos.platform.domain.report.domain;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface ReportRepository extends JpaRepository<Report, Long> {

    Optional<Report> findByTrackingId(String trackingId);

    Optional<Report> findByReporterIdAndIdempotencyKey(Long reporterId, UUID idempotencyKey);

    Page<Report> findByReporterId(Long reporterId, Pageable pageable);
}
