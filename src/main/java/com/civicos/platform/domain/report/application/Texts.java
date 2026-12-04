package com.civicos.platform.domain.report.application;

import com.civicos.platform.common.exception.CivicOSException;
import com.civicos.platform.common.exception.ErrorCode;

final class Texts {

    private Texts() {
    }

    /** Stripped free text, or null when blank. Refuses over-long text and stray control characters. */
    static String clean(String value, int maxCharacters, String name) {
        String text = value == null ? "" : value.strip();
        if (text.isEmpty()) {
            return null;
        }
        if (text.codePointCount(0, text.length()) > maxCharacters) {
            throw new CivicOSException(ErrorCode.VALIDATION_FAILED,
                    name + " must be at most " + maxCharacters + " characters");
        }
        if (text.chars().anyMatch(c -> Character.isISOControl(c) && c != '\n' && c != '\r' && c != '\t')) {
            throw new CivicOSException(ErrorCode.VALIDATION_FAILED, name + " contains invalid characters");
        }
        return text;
    }
}
