package com.civicos.platform.common.exception;

import com.civicos.platform.common.response.ApiResponse;
import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.FieldError;
import org.springframework.web.ErrorResponse;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.servlet.resource.NoResourceFoundException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler(CivicOSException.class)
    public ResponseEntity<ApiResponse<Void>> handleCivicOSException(
            CivicOSException ex,
            HttpServletRequest request) {

        log.warn("Domain exception on {}: [{}] {}",
                request.getRequestURI(),
                ex.getErrorCode().getCode(),
                ex.getMessage());

        ApiResponse.ApiError error = new ApiResponse.ApiError(
                ex.getErrorCode().getCode(),
                ex.getMessage(),
                null
        );

        return ResponseEntity
                .status(ex.getErrorCode().getHttpStatus())
                .body(ApiResponse.failure(error, getTraceId(), request.getRequestURI()));
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiResponse<Void>> handleValidationException(
            MethodArgumentNotValidException ex,
            HttpServletRequest request) {

        Map<String, List<String>> fieldErrors = ex.getBindingResult()
                .getFieldErrors()
                .stream()
                .collect(Collectors.groupingBy(
                        FieldError::getField,
                        Collectors.mapping(FieldError::getDefaultMessage, Collectors.toList())
                ));

        log.warn("Validation failed on {}: {}", request.getRequestURI(), fieldErrors);

        ApiResponse.ApiError error = new ApiResponse.ApiError(
                ErrorCode.VALIDATION_FAILED.getCode(),
                ErrorCode.VALIDATION_FAILED.getDefaultMessage(),
                fieldErrors
        );

        return ResponseEntity
                .status(HttpStatus.BAD_REQUEST)
                .body(ApiResponse.failure(error, getTraceId(), request.getRequestURI()));
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiResponse<Void>> handleUnreadableBody(
            HttpMessageNotReadableException ex,
            HttpServletRequest request) {

        // The exception message can quote the body, which may hold a password, so it is not logged
        log.warn("Unreadable request body on {}", request.getRequestURI());

        ApiResponse.ApiError error = new ApiResponse.ApiError(
                ErrorCode.BAD_REQUEST.getCode(),
                "Request body is missing or malformed",
                null
        );

        return ResponseEntity
                .status(HttpStatus.BAD_REQUEST)
                .body(ApiResponse.failure(error, getTraceId(), request.getRequestURI()));
    }

    @ExceptionHandler({
            MissingRequestHeaderException.class,
            MissingServletRequestParameterException.class,
            MethodArgumentTypeMismatchException.class})
    public ResponseEntity<ApiResponse<Void>> handleBadParameter(
            Exception ex,
            HttpServletRequest request) {

        log.warn("Missing or invalid parameter on {}", request.getRequestURI());

        ApiResponse.ApiError error = new ApiResponse.ApiError(
                ErrorCode.BAD_REQUEST.getCode(),
                "A required parameter is missing or invalid",
                null
        );

        return ResponseEntity
                .status(HttpStatus.BAD_REQUEST)
                .body(ApiResponse.failure(error, getTraceId(), request.getRequestURI()));
    }

    /** Two people changed the same record at once; the later one loses and nothing of theirs is kept. */
    @ExceptionHandler(OptimisticLockingFailureException.class)
    public ResponseEntity<ApiResponse<Void>> handleStaleVersion(
            OptimisticLockingFailureException ex,
            HttpServletRequest request) {

        log.warn("Concurrent change on {}", request.getRequestURI());

        ApiResponse.ApiError error = new ApiResponse.ApiError(
                ErrorCode.STALE_VERSION.getCode(),
                ErrorCode.STALE_VERSION.getDefaultMessage(),
                null
        );

        return ResponseEntity
                .status(ErrorCode.STALE_VERSION.getHttpStatus())
                .body(ApiResponse.failure(error, getTraceId(), request.getRequestURI()));
    }

    /** Spring's own refusals keep their status; without this the catch-all below turns them into 500. */
    @ExceptionHandler({
            HttpMediaTypeNotSupportedException.class,
            HttpMediaTypeNotAcceptableException.class,
            HttpRequestMethodNotSupportedException.class,
            NoResourceFoundException.class})
    public ResponseEntity<ApiResponse<Void>> handleRefusedRequest(
            Exception ex,
            HttpServletRequest request) {

        HttpStatusCode status = ((ErrorResponse) ex).getStatusCode();
        ErrorCode code = status.value() == 404 ? ErrorCode.RESOURCE_NOT_FOUND : ErrorCode.BAD_REQUEST;
        log.warn("Refused request on {}: {}", request.getRequestURI(), status.value());

        ApiResponse.ApiError error = new ApiResponse.ApiError(code.getCode(), code.getDefaultMessage(), null);

        return ResponseEntity
                .status(status)
                .body(ApiResponse.failure(error, getTraceId(), request.getRequestURI()));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiResponse<Void>> handleUnexpectedException(
            Exception ex,
            HttpServletRequest request) {

        log.error("Unexpected error on {}: {}", request.getRequestURI(), ex.getMessage(), ex);

        ApiResponse.ApiError error = new ApiResponse.ApiError(
                ErrorCode.INTERNAL_SERVER_ERROR.getCode(),
                ErrorCode.INTERNAL_SERVER_ERROR.getDefaultMessage(),
                null
        );

        return ResponseEntity
                .status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(ApiResponse.failure(error, request));
    }

    private String getTraceId() {
        String traceId = MDC.get("traceId");
        return traceId != null ? traceId : "unknown";
    }
}