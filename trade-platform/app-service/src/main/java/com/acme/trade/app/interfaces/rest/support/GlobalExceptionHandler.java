package com.acme.trade.app.interfaces.rest.support;

import com.acme.trade.app.interfaces.rest.dto.ApiErrorResponse;
import com.acme.trade.shared.error.BusinessException;
import com.acme.trade.shared.error.TradeErrorCode;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

@RestControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler(BusinessException.class)
    public ResponseEntity<ApiErrorResponse> handleBusiness(BusinessException e, HttpServletRequest request) {
        int status = e.errorCode().httpStatus();
        if (request.getRequestURI().endsWith("/access")
                && (e.errorCode() == TradeErrorCode.APP_NOT_FOUND
                || e.errorCode() == TradeErrorCode.APP_BINDING_NOT_FOUND)) {
            status = HttpStatus.FORBIDDEN.value();
        }
        return build(e.errorCode(), e.getMessage(), e.details(), status, request);
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiErrorResponse> handleInvalidArgument(
            MethodArgumentNotValidException e, HttpServletRequest request) {
        Map<String, Object> details = new LinkedHashMap<>();
        e.getBindingResult().getFieldErrors()
                .forEach(error -> details.put(error.getField(), error.getDefaultMessage()));
        return build(TradeErrorCode.VALIDATION_ERROR, TradeErrorCode.VALIDATION_ERROR.message(),
                details, HttpStatus.BAD_REQUEST.value(), request);
    }

    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<ApiErrorResponse> handleConstraintViolation(
            ConstraintViolationException e, HttpServletRequest request) {
        return build(TradeErrorCode.VALIDATION_ERROR, e.getMessage(), Map.of(),
                HttpStatus.BAD_REQUEST.value(), request);
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiErrorResponse> handleUnreadable(
            HttpMessageNotReadableException e, HttpServletRequest request) {
        return build(TradeErrorCode.VALIDATION_ERROR, "请求体无法解析", Map.of(),
                HttpStatus.BAD_REQUEST.value(), request);
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiErrorResponse> handleUnexpected(Exception e, HttpServletRequest request) {
        return build(TradeErrorCode.SYSTEM_ERROR, TradeErrorCode.SYSTEM_ERROR.message(), Map.of(),
                HttpStatus.INTERNAL_SERVER_ERROR.value(), request);
    }

    private ResponseEntity<ApiErrorResponse> build(
            TradeErrorCode errorCode,
            String message,
            Map<String, Object> details,
            int status,
            HttpServletRequest request) {
        String traceId = request.getHeader("X-Trace-Id");
        ApiErrorResponse body = new ApiErrorResponse(
                errorCode.code(), errorCode.name(),
                message == null || message.isBlank() ? errorCode.message() : message,
                traceId == null ? "" : traceId, Instant.now(), details);
        return ResponseEntity.status(status).body(body);
    }
}
