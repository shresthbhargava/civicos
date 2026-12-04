package com.civicos.platform.domain.report.application;

import com.civicos.platform.common.exception.CivicOSException;
import com.civicos.platform.common.exception.ErrorCode;
import com.civicos.platform.domain.account.application.AuthUser;
import com.civicos.platform.domain.account.domain.OfficerWards;
import com.civicos.platform.domain.account.domain.Role;
import com.civicos.platform.domain.account.domain.User;
import com.civicos.platform.domain.account.domain.UserRepository;
import com.civicos.platform.domain.department.domain.Department;
import com.civicos.platform.domain.department.domain.DepartmentRepository;
import com.civicos.platform.domain.report.domain.Report;
import com.civicos.platform.domain.report.domain.ReportEvent;
import com.civicos.platform.domain.report.domain.ReportEventRepository;
import com.civicos.platform.domain.report.domain.ReportEventType;
import com.civicos.platform.domain.report.domain.ReportRepository;
import com.civicos.platform.domain.report.domain.ReportStatus;
import com.civicos.platform.domain.report.domain.ReportWorkflow;
import jakarta.persistence.criteria.Predicate;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Staff actions. Each one changes the report and appends its history line in the same
 * transaction, so neither can happen without the other.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class StaffReportService {

    private static final int MAX_NOTE = 2000;

    private final ReportService reportService;
    private final ReportRepository reports;
    private final ReportEventRepository events;
    private final ReportViews views;
    private final UserRepository users;
    private final DepartmentRepository departments;
    private final OfficerWards officerWards;
    private final WardRouter router;

    @Transactional(readOnly = true)
    public ReportPage queue(AuthUser staff, String status, boolean unrouted, int page, int size) {
        PageRequest request = Paging.of(page, size);
        ReportStatus wanted = status == null ? null : parseStatus(status);
        // An officer sees one department only, and unrouted reports belong to none
        Set<String> wards = staff.role() == Role.OFFICER ? officerWards.of(staff.id()) : Set.of();
        if (staff.role() == Role.OFFICER && (staff.departmentId() == null || wards.isEmpty() || unrouted)) {
            return views.page(Page.empty(request));
        }
        Specification<Report> filter = (report, query, builder) -> {
            List<Predicate> all = new ArrayList<>();
            if (staff.role() == Role.OFFICER) {
                all.add(builder.equal(report.get("departmentId"), staff.departmentId()));
                all.add(builder.or(
                        builder.isNull(report.get("wardCode")),
                        report.get("wardCode").in(wards)));
            }
            if (wanted != null) {
                all.add(builder.equal(report.get("status"), wanted));
            }
            if (unrouted) {
                all.add(builder.isNull(report.get("departmentId")));
            }
            return builder.and(all.toArray(Predicate[]::new));
        };
        return views.page(reports.findAll(filter, request));
    }

    @Transactional
    public ReportDetail transition(String trackingId, TransitionRequest request, AuthUser staff) {
        Report report = reportService.visibleReport(trackingId, staff);
        requireCurrent(report, request.version());
        ReportStatus from = report.getStatus();
        ReportStatus to = parseStatus(request.toStatus());
        if (!ReportWorkflow.allows(from, to)) {
            throw notAllowed("A " + from + " report cannot become " + to);
        }
        String note = Texts.clean(request.note(), MAX_NOTE, "Note");

        switch (to) {
            case ACKNOWLEDGED -> {
                if (report.getDepartmentId() == null) {
                    throw notAllowed("A department must be set before a report is acknowledged");
                }
            }
            case ASSIGNED -> report.setAssignedOfficerId(officerToAssign(report, request.officerId(), staff));
            case IN_PROGRESS -> requireAssignedOrAdmin(report, staff);
            case RESOLVED -> {
                requireAssignedOrAdmin(report, staff);
                requireNote(note, "Explain how this was resolved");
            }
            case REJECTED -> requireNote(note, "Give the reason for rejecting this report");
            case SUBMITTED -> throw notAllowed("A report cannot return to SUBMITTED");
        }

        report.setStatus(to);
        record(report, staff, ReportEventType.STATUS_CHANGED, from, to, note,
                to == ReportStatus.RESOLVED || to == ReportStatus.REJECTED);
        return saved(report, staff);
    }

    @Transactional
    public ReportDetail setDepartment(String trackingId, SetDepartmentRequest request, AuthUser admin) {
        Report report = reportService.visibleReport(trackingId, admin);
        requireCurrent(report, request.version());
        if (report.getStatus() != ReportStatus.SUBMITTED) {
            throw notAllowed("The department can only be set while a report is SUBMITTED");
        }
        Department department = department(request.departmentCode());
        if (!department.isDemo()) {
            throw invalid("Only demonstration departments can receive reports");
        }
        if (department.getId().equals(report.getDepartmentId())) {
            throw invalid("The report is already with that department");
        }
        report.setDepartmentId(department.getId());
        report.setSuggestedOfficerId(router.suggestedOfficer(department.getId(), report.getWardCode()));
        record(report, admin, ReportEventType.DEPARTMENT_SET, report.getStatus(), null,
                "Sent to " + department.getName(), true);
        return saved(report, admin);
    }

    @Transactional
    public ReportDetail reassign(String trackingId, ReassignRequest request, AuthUser admin) {
        Report report = reportService.visibleReport(trackingId, admin);
        requireCurrent(report, request.version());
        if (report.getStatus() != ReportStatus.ASSIGNED && report.getStatus() != ReportStatus.IN_PROGRESS) {
            throw notAllowed("Only an assigned or in-progress report can be reassigned");
        }
        Long officerId = validOfficer(report, request.officerId()).getId();
        if (officerId.equals(report.getAssignedOfficerId())) {
            throw invalid("The report is already assigned to that officer");
        }
        report.setAssignedOfficerId(officerId);
        record(report, admin, ReportEventType.REASSIGNED, report.getStatus(), null, null, false);
        return saved(report, admin);
    }

    /** @param wardCode when given, only officers covering that ward */
    @Transactional(readOnly = true)
    public List<OfficerOption> officers(String departmentCode, String wardCode) {
        return users.findByRoleAndDepartmentIdOrderByDisplayName(Role.OFFICER, department(departmentCode).getId())
                .stream()
                .filter(officer -> wardCode == null || officerWards.of(officer.getId()).contains(wardCode))
                .map(officer -> new OfficerOption(officer.getId(), officer.getDisplayName()))
                .toList();
    }

    @Transactional(readOnly = true)
    public List<DepartmentOption> demoDepartments() {
        return departments.findByDemoTrueOrderByName().stream()
                .map(department -> new DepartmentOption(department.getCode(), department.getName()))
                .toList();
    }

    private Long officerToAssign(Report report, Long requested, AuthUser staff) {
        if (staff.role() == Role.OFFICER) {
            if (requested != null && !requested.equals(staff.id())) {
                throw forbidden("Officers can only assign reports to themselves");
            }
            return validOfficer(report, staff.id()).getId();
        }
        return validOfficer(report, requested).getId();
    }

    private User validOfficer(Report report, Long officerId) {
        if (officerId == null) {
            throw invalid("Choose an officer");
        }
        return users.findById(officerId)
                .filter(user -> user.getRole() == Role.OFFICER)
                .filter(user -> Objects.equals(user.getDepartmentId(), report.getDepartmentId()))
                .filter(user -> ReportService.covers(officerWards.of(user.getId()), report))
                .orElseThrow(() -> invalid("That officer does not cover the report's department and ward"));
    }

    private Department department(String code) {
        if (code == null || code.isBlank() || code.chars().anyMatch(Character::isISOControl)) {
            throw invalid("A department code is required");
        }
        return departments.findByCode(code)
                .orElseThrow(() -> new CivicOSException(ErrorCode.DEPARTMENT_NOT_FOUND));
    }

    private void record(Report report, AuthUser actor, ReportEventType type, ReportStatus from,
                        ReportStatus to, String note, boolean citizenVisible) {
        events.save(ReportEvent.builder()
                .reportId(report.getId())
                .actorId(actor.id())
                .actorRole(actor.role())
                .type(type)
                .fromStatus(from)
                .toStatus(to)
                .note(note)
                .citizenVisible(citizenVisible)
                .createdAt(Instant.now().truncatedTo(ChronoUnit.MICROS))
                .build());
        log.info("Report {}: {} by user {}", report.getTrackingId(), type, actor.id());
    }

    private ReportDetail saved(Report report, AuthUser viewer) {
        // Flushed here so a concurrent change fails now and the new version is returned
        reports.saveAndFlush(report);
        return views.detail(report, viewer);
    }

    private static void requireCurrent(Report report, Long version) {
        if (version == null) {
            throw invalid("The report version is required");
        }
        if (version != report.getVersion()) {
            throw new CivicOSException(ErrorCode.STALE_VERSION);
        }
    }

    private static void requireAssignedOrAdmin(Report report, AuthUser staff) {
        if (staff.role() != Role.ADMIN && !staff.id().equals(report.getAssignedOfficerId())) {
            throw forbidden("Only the assigned officer can do this");
        }
    }

    private static void requireNote(String note, String message) {
        if (note == null) {
            throw invalid(message);
        }
    }

    private static ReportStatus parseStatus(String status) {
        for (ReportStatus known : ReportStatus.values()) {
            if (known.name().equals(status)) {
                return known;
            }
        }
        throw invalid("Unknown status");
    }

    private static CivicOSException invalid(String message) {
        return new CivicOSException(ErrorCode.VALIDATION_FAILED, message);
    }

    private static CivicOSException notAllowed(String message) {
        return new CivicOSException(ErrorCode.INVALID_STATUS_TRANSITION, message);
    }

    private static CivicOSException forbidden(String message) {
        return new CivicOSException(ErrorCode.FORBIDDEN, message);
    }
}
