package com.civicos.platform.domain.report.application;

import com.civicos.platform.common.exception.CivicOSException;
import com.civicos.platform.common.exception.ErrorCode;
import com.civicos.platform.domain.account.application.AuthUser;
import com.civicos.platform.domain.account.domain.OfficerWards;
import com.civicos.platform.domain.department.domain.DepartmentRepository;
import com.civicos.platform.domain.report.domain.Report;
import com.civicos.platform.domain.report.domain.ReportCategoryRepository;
import com.civicos.platform.domain.report.domain.ReportEvent;
import com.civicos.platform.domain.report.domain.ReportEventRepository;
import com.civicos.platform.domain.report.domain.ReportEventType;
import com.civicos.platform.domain.report.domain.ReportRepository;
import com.civicos.platform.domain.report.domain.ReportStatus;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

@Slf4j
@Service
@RequiredArgsConstructor
public class ReportService {

    private static final int MAX_DESCRIPTION = 5000;
    private static final int MAX_ADDRESS_HINT = 200;
    private static final int ATTEMPTS = 3;
    private static final Pattern TRACKING_ID = Pattern.compile("[A-Za-z0-9-]{1,20}");

    private final ReportRepository reports;
    private final ReportEventRepository events;
    private final ReportCategoryRepository categories;
    private final TrackingIdGenerator trackingIds;
    private final ReportViews views;
    private final WardRouter router;
    private final DepartmentRepository departments;
    private final OfficerWards officerWards;
    private final TransactionTemplate transaction;

    /** @param created false when the same submission had already been accepted */
    public record Filed(ReportDetail report, boolean created) {
    }

    public List<CategoryOption> categories() {
        return categories.findAll(Sort.by("name")).stream()
                .map(category -> new CategoryOption(category.getCode(), category.getName()))
                .toList();
    }

    // Not transactional itself: a duplicate must roll back only its own attempt
    public Filed file(CreateReportRequest request, UUID idempotencyKey, AuthUser citizen) {
        Report draft = validated(request);
        for (int attempt = 1; ; attempt++) {
            Optional<Report> existing = reports.findByReporterIdAndIdempotencyKey(citizen.id(), idempotencyKey);
            if (existing.isPresent()) {
                return new Filed(view(existing.get().getTrackingId(), citizen), false);
            }
            try {
                String trackingId = transaction.execute(status -> insert(draft, idempotencyKey, citizen));
                return new Filed(view(trackingId, citizen), true);
            } catch (DataIntegrityViolationException e) {
                // Either the same submission won the race or the tracking ID collided
                if (attempt >= ATTEMPTS) {
                    throw e;
                }
            }
        }
    }

    public List<WardView> wards() {
        return router.wards();
    }

    @Transactional(readOnly = true)
    public ReportPage mine(AuthUser citizen, int page, int size) {
        PageRequest request = Paging.of(page, size);
        return views.page(reports.findByReporterId(citizen.id(), request));
    }

    @Transactional(readOnly = true)
    public ReportDetail view(String trackingId, AuthUser viewer) {
        return views.detail(visibleReport(trackingId, viewer), viewer);
    }

    /** A report the viewer may not see is reported exactly like one that does not exist. */
    Report visibleReport(String trackingId, AuthUser viewer) {
        Optional<Report> found = trackingId != null && TRACKING_ID.matcher(trackingId).matches()
                ? reports.findByTrackingId(trackingId)
                : Optional.empty();
        return found.filter(report -> maySee(viewer, report))
                .orElseThrow(() -> new CivicOSException(ErrorCode.REPORT_NOT_FOUND));
    }

    private boolean maySee(AuthUser viewer, Report report) {
        return switch (viewer.role()) {
            case ADMIN -> true;
            case OFFICER -> report.getDepartmentId() != null
                    && report.getDepartmentId().equals(viewer.departmentId())
                    && covers(officerWards.of(viewer.id()), report);
            case CITIZEN -> report.getReporterId().equals(viewer.id());
        };
    }

    /** A report without a ward predates wards and belongs to anyone in the department who covers any. */
    static boolean covers(Set<String> wards, Report report) {
        return !wards.isEmpty() && (report.getWardCode() == null || wards.contains(report.getWardCode()));
    }

    private String insert(Report draft, UUID idempotencyKey, AuthUser citizen) {
        // Nothing is guessed: a point outside every ward is refused
        Route route = router.route(draft.getLatitude(), draft.getLongitude(), draft.getCategoryCode())
                .orElseThrow(() -> new CivicOSException(ErrorCode.OUTSIDE_SERVICE_AREA));

        Report report = new Report();
        // Kept on the report, so later rule changes do not rewrite where it went
        report.setWardCode(route.wardCode());
        report.setDepartmentId(route.departmentId());
        report.setSuggestedOfficerId(route.suggestedOfficerId());
        report.setTrackingId(trackingIds.next());
        report.setReporterId(citizen.id());
        report.setIdempotencyKey(idempotencyKey);
        report.setCategoryCode(draft.getCategoryCode());
        report.setDescription(draft.getDescription());
        report.setLatitude(draft.getLatitude());
        report.setLongitude(draft.getLongitude());
        report.setAddressHint(draft.getAddressHint());
        report = reports.saveAndFlush(report);

        events.save(ReportEvent.builder()
                .reportId(report.getId())
                .actorId(citizen.id())
                .actorRole(citizen.role())
                .type(ReportEventType.SUBMITTED)
                .toStatus(ReportStatus.SUBMITTED)
                .citizenVisible(true)
                .createdAt(report.getCreatedAt())
                .build());
        if (route.departmentId() != null) {
            recordRouting(report, route);
        }
        log.info("Report filed: {} category={}", report.getTrackingId(), report.getCategoryCode());
        return report.getTrackingId();
    }

    private void recordRouting(Report report, Route route) {
        String department = departments.findById(route.departmentId()).orElseThrow().getName();
        events.save(ReportEvent.builder()
                .reportId(report.getId())
                .type(ReportEventType.ROUTED)
                .toStatus(ReportStatus.SUBMITTED)
                .note("Sent to " + department + " (" + route.wardName() + ")")
                .citizenVisible(true)
                .createdAt(report.getCreatedAt())
                .build());
    }

    private Report validated(CreateReportRequest request) {
        Report draft = new Report();
        boolean knownCategory = categories().stream()
                .anyMatch(category -> category.code().equals(request.categoryCode()));
        if (!knownCategory) {
            throw invalid("A known category is required");
        }
        draft.setCategoryCode(request.categoryCode());

        String description = Texts.clean(request.description(), MAX_DESCRIPTION, "Description");
        if (description == null) {
            throw invalid("A description is required");
        }
        draft.setDescription(description);
        draft.setAddressHint(Texts.clean(request.addressHint(), MAX_ADDRESS_HINT, "Address hint"));
        draft.setLatitude(coordinate(request.latitude(), 90, "Latitude"));
        draft.setLongitude(coordinate(request.longitude(), 180, "Longitude"));
        return draft;
    }

    private static double coordinate(Double value, double limit, String name) {
        if (value == null || !Double.isFinite(value) || Math.abs(value) > limit) {
            throw invalid(name + " must be a number between -" + (int) limit + " and " + (int) limit);
        }
        return value;
    }

    private static CivicOSException invalid(String message) {
        return new CivicOSException(ErrorCode.VALIDATION_FAILED, message);
    }
}
