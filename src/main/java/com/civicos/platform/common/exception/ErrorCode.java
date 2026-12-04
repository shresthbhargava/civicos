package com.civicos.platform.common.exception;

import org.springframework.http.HttpStatus;

public enum ErrorCode {

    // Generic
    INTERNAL_SERVER_ERROR("INTERNAL_SERVER_ERROR", "An unexpected error occurred", HttpStatus.INTERNAL_SERVER_ERROR),
    VALIDATION_FAILED("VALIDATION_FAILED", "Request validation failed", HttpStatus.BAD_REQUEST),
    RESOURCE_NOT_FOUND("RESOURCE_NOT_FOUND", "The requested resource was not found", HttpStatus.NOT_FOUND),
    BAD_REQUEST("BAD_REQUEST", "Invalid request", HttpStatus.BAD_REQUEST),
    UNAUTHENTICATED("UNAUTHENTICATED", "Sign in is required", HttpStatus.UNAUTHORIZED),
    FORBIDDEN("FORBIDDEN", "You do not have access to this resource", HttpStatus.FORBIDDEN),
    RATE_LIMITED("RATE_LIMITED", "Too many requests. Try again in a minute.", HttpStatus.TOO_MANY_REQUESTS),

    // Domain - Account
    EMAIL_ALREADY_REGISTERED("EMAIL_ALREADY_REGISTERED", "An account with this email already exists", HttpStatus.CONFLICT),
    INVALID_CREDENTIALS("INVALID_CREDENTIALS", "Invalid email or password", HttpStatus.UNAUTHORIZED),

    // Domain - Report
    REPORT_NOT_FOUND("REPORT_NOT_FOUND", "Report not found", HttpStatus.NOT_FOUND),
    OUTSIDE_SERVICE_AREA("OUTSIDE_SERVICE_AREA", "This location is outside the demonstration wards.",
            HttpStatus.BAD_REQUEST),
    INVALID_STATUS_TRANSITION("INVALID_STATUS_TRANSITION", "Invalid status transition", HttpStatus.BAD_REQUEST),
    STALE_VERSION("STALE_VERSION", "This report has changed since you opened it", HttpStatus.CONFLICT),

    FILE_TOO_LARGE("FILE_TOO_LARGE", "A photo can be at most 5 MB", HttpStatus.PAYLOAD_TOO_LARGE),

    // Domain - Incident
    INCIDENT_NOT_FOUND("INCIDENT_NOT_FOUND", "Incident not found", HttpStatus.NOT_FOUND),


    // Domain - Department
    DEPARTMENT_NOT_FOUND("DEPARTMENT_NOT_FOUND", "Department not found", HttpStatus.NOT_FOUND),
    DEPARTMENT_ALREADY_EXISTS("DEPARTMENT_ALREADY_EXISTS", "Department already exists", HttpStatus.CONFLICT);


    private final String code;
    private final String defaultMessage;
    private final HttpStatus httpStatus;

    ErrorCode(String code, String defaultMessage, HttpStatus httpStatus) {
        this.code = code;
        this.defaultMessage = defaultMessage;
        this.httpStatus = httpStatus;
    }

    public String getCode() { return code; }
    public String getDefaultMessage() { return defaultMessage; }
    public HttpStatus getHttpStatus() { return httpStatus; }
}