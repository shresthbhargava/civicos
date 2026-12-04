package com.civicos.platform.domain.report.application;

import org.springframework.stereotype.Component;

import java.security.SecureRandom;
import java.time.Year;

/** Random references such as CIV-2026-7K3F9Q2M. They identify a report; they do not grant access to it. */
@Component
public class TrackingIdGenerator {

    // No 0, 1, I, L, O or U, so an ID survives being read aloud or copied by hand
    private static final String ALPHABET = "23456789ABCDEFGHJKMNPQRSTVWXYZ";
    private static final int LENGTH = 8;

    private final SecureRandom random = new SecureRandom();

    public String next() {
        StringBuilder id = new StringBuilder("CIV-").append(Year.now().getValue()).append('-');
        for (int i = 0; i < LENGTH; i++) {
            id.append(ALPHABET.charAt(random.nextInt(ALPHABET.length())));
        }
        return id.toString();
    }
}
