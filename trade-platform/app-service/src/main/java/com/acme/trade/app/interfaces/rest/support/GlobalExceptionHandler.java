package com.acme.trade.app.interfaces.rest.support;

import com.acme.trade.app.interfaces.rest.dto.ApiErrorResponse;
import com.acme.trade.shared.error.BusinessException;
import com.acme.trade.shared.error.SystemException;
import com.acme.trade.shared.error.TradeErrorCode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.time.Instant;
import java.util.Map;

/**
 * 统一异常出口：业务异常按错误码映射 HTTP 状态，系统异常返回 5xx。
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(BusinessException.class)
    public ResponseEntity<ApiErrorResponse> handleBusiness(BusinessException e) {
        log.warn("业务异常 code={} message={}", e.errorCode().code(), e.getMessage());
        return build(e.errorCode(), e.getMessage(), e.details());
    }

    @ExceptionHandler(SystemException.class)
    public ResponseEntity<ApiErrorResponse> handleSystem(SystemException e) {
        log.error("系统异常 code={} message={}", e.errorCode().code(), e.getMessage(), e);
        return build(e.errorCode(), e.getMessage(), Map.of());
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiErrorResponse> handleUnreadable(HttpMessageNotReadableException e) {
        return build(TradeErrorCode.VALIDATION_ERROR, "请求体无法解析", Map.of());
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ApiErrorResponse> handleIllegalArgument(IllegalArgumentException e) {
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
                message == null || message.isBlank() ? errorCode.message() : message,
                "",
                Instant.now(),
                details == null ? Map.of() : details);
        HttpStatus status = HttpStatus.resolve(errorCode.httpStatus());
        return ResponseEntity.status(status == null ? HttpStatus.INTERNAL_SERVER_ERROR : status).body(body);
    }
}
