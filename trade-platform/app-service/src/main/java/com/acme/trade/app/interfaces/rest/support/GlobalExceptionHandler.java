package com.acme.trade.app.interfaces.rest.support;

import com.acme.trade.app.application.AppRegistryException;
import com.acme.trade.app.interfaces.rest.dto.ApiErrorResponse;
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
 * 统一异常出口：业务错误返回 4xx 且携带 bizCode，未预期异常返回 500。
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(AppRegistryException.class)
    public ResponseEntity<ApiErrorResponse> handleRegistry(AppRegistryException e) {
        log.warn("应用登记业务异常 bizCode={} message={}", e.bizCode(), e.getMessage());
        return ResponseEntity.status(HttpStatus.resolve(e.httpStatus()))
                .body(new ApiErrorResponse(e.bizCode(), e.bizCode(), e.getMessage(),
                        "", Instant.now(), Map.of()));
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiErrorResponse> handleUnreadable(HttpMessageNotReadableException e) {
        return ResponseEntity.badRequest()
                .body(new ApiErrorResponse("VALIDATION_ERROR", "VALIDATION_ERROR",
                        "请求体无法解析", "", Instant.now(), Map.of()));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiErrorResponse> handleUnexpected(Exception e) {
        log.error("应用登记服务未预期异常", e);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(new ApiErrorResponse("SYSTEM_ERROR", "SYSTEM_ERROR",
                        "系统内部错误", "", Instant.now(), Map.of()));
    }
}
