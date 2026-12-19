package com.acme.trade.product.interfaces.rest.support;

import com.acme.trade.product.interfaces.rest.dto.ApiErrorResponse;
import com.acme.trade.shared.error.BusinessException;
import com.acme.trade.shared.error.DuplicateResourceException;
import com.acme.trade.shared.error.SystemException;
import com.acme.trade.shared.error.TradeErrorCode;
import jakarta.validation.ConstraintViolationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 统一异常出口：业务异常返回 4xx，系统异常返回 5xx，均携带错误码与追踪号。
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);
    private static final String MDC_TRACE_ID = "traceId";

    @ExceptionHandler(BusinessException.class)
    public ResponseEntity<ApiErrorResponse> handleBusiness(BusinessException e) {
        TradeErrorCode errorCode = e.errorCode();
        log.warn("业务异常 code={} bizCode={} message={}", errorCode.code(), errorCode.name(), e.getMessage());
        return build(errorCode, e.getMessage(), e.details());
    }

    @ExceptionHandler(SystemException.class)
    public ResponseEntity<ApiErrorResponse> handleSystem(SystemException e) {
        TradeErrorCode errorCode = e.errorCode();
        log.error("系统异常 code={} message={}", errorCode.code(), e.getMessage(), e);
        return build(errorCode, e.getMessage(), Map.of());
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiErrorResponse> handleInvalidArgument(MethodArgumentNotValidException e) {
        Map<String, Object> details = new LinkedHashMap<>();
        e.getBindingResult().getFieldErrors()
                .forEach(error -> details.put(error.getField(), error.getDefaultMessage()));
        return build(TradeErrorCode.VALIDATION_ERROR, TradeErrorCode.VALIDATION_ERROR.message(), details);
    }

    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<ApiErrorResponse> handleConstraintViolation(ConstraintViolationException e) {
        return build(TradeErrorCode.VALIDATION_ERROR, e.getMessage(), Map.of());
    }

    @ExceptionHandler(MissingRequestHeaderException.class)
    public ResponseEntity<ApiErrorResponse> handleMissingHeader(MissingRequestHeaderException e) {
        return build(TradeErrorCode.VALIDATION_ERROR, "缺少必要请求头: " + e.getHeaderName(), Map.of());
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiErrorResponse> handleUnreadable(HttpMessageNotReadableException e) {
        return build(TradeErrorCode.VALIDATION_ERROR, "请求体无法解析", Map.of());
    }

    @ExceptionHandler(DuplicateResourceException.class)
    public ResponseEntity<ApiErrorResponse> handleDuplicate(DuplicateResourceException e) {
        log.warn("唯一约束冲突 message={}", e.getMessage());
        return build(TradeErrorCode.CONCURRENT_MODIFICATION, e.getMessage(), Map.of());
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ApiErrorResponse> handleIllegalArgument(IllegalArgumentException e) {
        log.warn("参数不合法 message={}", e.getMessage());
        return build(TradeErrorCode.VALIDATION_ERROR, e.getMessage(), Map.of());
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiErrorResponse> handleUnexpected(Exception e) {
        log.error("未预期异常", e);
        return build(TradeErrorCode.SYSTEM_ERROR, TradeErrorCode.SYSTEM_ERROR.message(), Map.of());
    }

    private ResponseEntity<ApiErrorResponse> build(TradeErrorCode errorCode, String message,
                                                   Map<String, Object> details) {
        ApiErrorResponse body = new ApiErrorResponse(
                errorCode.code(),
                errorCode.name(),
                message == null || message.isBlank() ? errorCode.message() : message,
                currentTraceId(),
                Instant.now(),
                details);
        HttpStatus status = HttpStatus.resolve(errorCode.httpStatus());
        return ResponseEntity.status(status == null ? HttpStatus.INTERNAL_SERVER_ERROR : status).body(body);
    }

    private String currentTraceId() {
        String traceId = MDC.get(MDC_TRACE_ID);
        return traceId == null ? "" : traceId;
    }
}
