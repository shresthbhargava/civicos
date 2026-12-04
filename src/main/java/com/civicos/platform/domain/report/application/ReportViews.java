package com.civicos.platform.domain.report.application;

import com.civicos.platform.domain.account.application.AuthUser;
import com.civicos.platform.domain.account.domain.Role;
import com.civicos.platform.domain.account.domain.User;
import com.civicos.platform.domain.account.domain.UserRepository;
import com.civicos.platform.domain.department.domain.Department;
import com.civicos.platform.domain.department.domain.DepartmentRepository;
import com.civicos.platform.domain.report.domain.Report;
import com.civicos.platform.domain.report.domain.ReportCategory;
import com.civicos.platform.domain.report.domain.ReportCategoryRepository;
import com.civicos.platform.domain.report.domain.ReportEvent;
import com.civicos.platform.domain.report.domain.ReportEventRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Turns stored reports into what a given viewer may see. Citizens never receive an officer's
 * name or id or an internal note, and nobody receives the reporter's name or email.
 */
@Component
@RequiredArgsConstructor
class ReportViews {

    private final ReportCategoryRepository categories;
    private final DepartmentRepository departments;
    private final ReportEventRepository events;
    private final UserRepository users;
    private final WardRouter router;

    ReportPage page(Page<Report> reports) {
        Map<String, String> categoryNames = categoryNames();
        Map<String, String> wardNames = wardNames();
        Map<Long, Department> byId = departments
                .findAllById(reports.stream().map(Report::getDepartmentId).filter(Objects::nonNull).toList())
                .stream()
                .collect(Collectors.toMap(Department::getId, Function.identity()));
        List<ReportSummary> items = reports.stream()
                .map(report -> summary(report, categoryNames, wardNames,
                        report.getDepartmentId() == null ? null : byId.get(report.getDepartmentId())))
                .toList();
        return new ReportPage(items, reports.getNumber(), reports.getSize(), reports.getTotalElements());
    }

    ReportDetail detail(Report report, AuthUser viewer) {
        boolean staff = viewer.role() != Role.CITIZEN;
        Department department = report.getDepartmentId() == null
                ? null
                : departments.findById(report.getDepartmentId()).orElse(null);
        Long officerId = report.getAssignedOfficerId();
        Map<String, String> wardNames = wardNames();
        String ward = report.getWardCode() == null ? null : wardNames.get(report.getWardCode());
        String handlerLabel = officerId == null || department == null
                ? null
                : "Demo officer, " + department.getName() + (ward == null ? "" : ", " + ward);
        String officerName = staff && officerId != null
                ? users.findById(officerId).map(User::getDisplayName).orElse(null)
                : null;
        List<ReportEventView> history = events.findByReportIdOrderByIdAsc(report.getId()).stream()
                .map(event -> eventView(event, viewer, staff))
                .toList();

        return new ReportDetail(
                summary(report, categoryNames(), wardNames, department),
                report.getDescription(),
                report.getLatitude(),
                report.getLongitude(),
                report.getAddressHint(),
                report.getVersion(),
                handlerLabel,
                officerName,
                staff ? officerId : null,
                staff ? report.getSuggestedOfficerId() : null,
                history);
    }

    private Map<String, String> categoryNames() {
        return categories.findAll().stream()
                .collect(Collectors.toMap(ReportCategory::getCode, ReportCategory::getName));
    }

    private Map<String, String> wardNames() {
        return router.wards().stream().collect(Collectors.toMap(WardView::code, WardView::name));
    }

    private static ReportSummary summary(Report report, Map<String, String> categoryNames,
                                         Map<String, String> wardNames, Department department) {
        return new ReportSummary(
                report.getTrackingId(),
                categoryNames.get(report.getCategoryCode()),
                report.getStatus().name(),
                department == null ? null : department.getCode(),
                department == null ? null : department.getName(),
                report.getWardCode(),
                report.getWardCode() == null ? null : wardNames.get(report.getWardCode()),
                report.getCreatedAt(),
                report.getUpdatedAt());
    }

    private static ReportEventView eventView(ReportEvent event, AuthUser viewer, boolean staff) {
        return new ReportEventView(
                event.getType().name(),
                event.getFromStatus() == null ? null : event.getFromStatus().name(),
                event.getToStatus() == null ? null : event.getToStatus().name(),
                staff || event.isCitizenVisible() ? event.getNote() : null,
                actorLabel(event, viewer),
                event.getCreatedAt());
    }

    private static String actorLabel(ReportEvent event, AuthUser viewer) {
        if (event.getActorRole() == null) {
            return "Automatic routing";
        }
        if (viewer.id().equals(event.getActorId())) {
            return "You";
        }
        return switch (event.getActorRole()) {
            case ADMIN -> "Admin";
            case OFFICER -> "Demo officer";
            case CITIZEN -> "Reporter";
        };
    }
}
