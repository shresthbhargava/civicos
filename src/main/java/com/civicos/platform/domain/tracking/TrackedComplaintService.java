package com.civicos.platform.domain.tracking;

import com.civicos.platform.common.exception.CivicOSException;
import com.civicos.platform.common.exception.ErrorCode;
import lombok.RequiredArgsConstructor;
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

    private final TrackedComplaintRepository complaints;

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
