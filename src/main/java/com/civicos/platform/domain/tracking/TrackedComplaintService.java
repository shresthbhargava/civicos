package com.civicos.platform.domain.tracking;

import com.civicos.platform.common.exception.CivicOSException;
import com.civicos.platform.common.exception.ErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;

/** Each user sees and changes only their own list. */
@Service
@RequiredArgsConstructor
public class TrackedComplaintService {

    private static final int MAX_PER_USER = 100;
    private static final int MAX_LIMIT_HOURS = 24 * 365;

    /** Below this many different people tracking (or resolving), a total could describe one person's complaint. */
    static final int MINIMUM_FOR_TOTALS = 5;

    private final TrackedComplaintRepository complaints;
    private final JdbcTemplate jdbc;

    @Transactional(readOnly = true)
    public List<TrackedComplaintView> list(Long userId) {
        return complaints.findByUserIdOrderByIdDesc(userId).stream().map(TrackedComplaintView::of).toList();
    }

    @Transactional
    public TrackedComplaintView add(Long userId, TrackedComplaintRequest request) {
        if (complaints.countByUserId(userId) >= MAX_PER_USER) {
            throw invalid("You can track at most " + MAX_PER_USER + " complaints. Remove one first.");
        }
        LocalDate filedOn = request.filedOn();
        // A day of grace covers time zones ahead of the server
        if (filedOn == null || filedOn.isBefore(LocalDate.of(2000, 1, 1))
                || filedOn.isAfter(LocalDate.now().plusDays(1))) {
            throw invalid("Give the date you complained, not in the future");
        }
        Integer limit = request.limitHours();
        if (limit != null && (limit < 1 || limit > MAX_LIMIT_HOURS)) {
            throw invalid("Invalid time limit");
        }
        return TrackedComplaintView.of(complaints.save(TrackedComplaint.builder()
                .userId(userId)
                .state(text(request.state(), 60, "State"))
                .problem(text(request.problem(), 120, "Problem"))
                .body(text(request.body(), 200, "Responsible body"))
                .reference(text(request.reference(), 60, "Reference number"))
                .filedOn(filedOn)
                .limitHours(limit)
                .build()));
    }

    @Transactional
    public TrackedComplaintView resolve(Long userId, Long id, TrackedComplaintResolution request) {
        TrackedComplaint found = complaints.findByIdAndUserId(id, userId)
                .orElseThrow(() -> new CivicOSException(ErrorCode.RESOURCE_NOT_FOUND));
        LocalDate resolvedOn = request == null ? null : request.resolvedOn();
        if (resolvedOn != null && (resolvedOn.isBefore(found.getFiledOn())
                || resolvedOn.isAfter(LocalDate.now().plusDays(1)))) {
            throw invalid("Give the date it was resolved: not before you complained, and not in the future");
        }
        found.setResolvedOn(resolvedOn);
        return TrackedComplaintView.of(found);
    }

    /** Totals for one state, with counts held back where they could point to one person's complaint. */
    @Transactional(readOnly = true)
    public OutcomeView outcomes(String state) {
        String name = state == null ? "" : state.strip();
        return jdbc.queryForObject("""
                SELECT count(*) AS tracked,
                       count(resolved_on) AS resolved,
                       count(DISTINCT user_id) AS people,
                       count(DISTINCT user_id) FILTER (WHERE resolved_on IS NOT NULL) AS people_resolved,
                       percentile_disc(0.5) WITHIN GROUP (ORDER BY resolved_on - filed_on)
                           FILTER (WHERE resolved_on IS NOT NULL) AS median_days
                FROM tracked_complaints WHERE state = ?
                """, (row, n) -> {
            // Thresholds count people, not rows: one account adding entries must not unlock a stranger's
            if (row.getInt("people") < MINIMUM_FOR_TOTALS) {
                return new OutcomeView(name, null, null, null, MINIMUM_FOR_TOTALS);
            }
            int tracked = row.getInt("tracked");
            if (row.getInt("people_resolved") < MINIMUM_FOR_TOTALS) {
                return new OutcomeView(name, tracked, null, null, MINIMUM_FOR_TOTALS);
            }
            return new OutcomeView(name, tracked, row.getInt("resolved"), row.getInt("median_days"),
                    MINIMUM_FOR_TOTALS);
        }, name);
    }

    @Transactional
    public void remove(Long userId, Long id) {
        // Someone else's entry looks exactly like one that does not exist
        TrackedComplaint found = complaints.findByIdAndUserId(id, userId)
                .orElseThrow(() -> new CivicOSException(ErrorCode.RESOURCE_NOT_FOUND));
        complaints.delete(found);
    }

    private static String text(String value, int max, String name) {
        String text = value == null ? "" : value.strip();
        if (text.isEmpty() || text.length() > max || text.chars().anyMatch(Character::isISOControl)) {
            throw invalid(name + " is required and must be at most " + max + " characters");
        }
        return text;
    }

    private static CivicOSException invalid(String message) {
        return new CivicOSException(ErrorCode.VALIDATION_FAILED, message);
    }
}
