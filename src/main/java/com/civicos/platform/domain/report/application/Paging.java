package com.civicos.platform.domain.report.application;

import com.civicos.platform.common.exception.CivicOSException;
import com.civicos.platform.common.exception.ErrorCode;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;

final class Paging {

    private static final int MAX_SIZE = 50;
    private static final int MAX_PAGE = 100_000;

    private Paging() {
    }

    /** Newest first. */
    static PageRequest of(int page, int size) {
        if (page < 0 || page > MAX_PAGE || size < 1) {
            throw new CivicOSException(ErrorCode.VALIDATION_FAILED, "Invalid page or size");
        }
        return PageRequest.of(page, Math.min(size, MAX_SIZE), Sort.by(Sort.Direction.DESC, "id"));
    }
}
