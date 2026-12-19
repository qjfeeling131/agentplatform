package com.acme.trade.payment.interfaces.rest;

import com.acme.trade.payment.application.ChannelNotificationService;
import com.acme.trade.shared.error.SystemException;
import com.acme.trade.shared.error.TradeErrorCode;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 表单编码的渠道异步回调入口（支付宝等传统支付渠道使用
 * {@code application/x-www-form-urlencoded} 推送通知）。
 *
 * <p>与 {@link ChannelCallbackController} 的 JSON 入口按 Content-Type 共存于同一路径；
 * 这里把表单参数拍平为 JSON 字符串后复用 {@link ChannelNotificationService} 的
 * “解析 → 路由 → 验签 → 幂等 → 状态机”链路。支付宝要求成功时响应纯文本 {@code success}，
 * 否则会按策略重复通知。</p>
 */
@RestController
@RequestMapping("/api/v1/channel-callbacks")
public class ChannelFormCallbackController {

    private final ChannelNotificationService notificationService;
    private final ObjectMapper objectMapper;

    public ChannelFormCallbackController(ChannelNotificationService notificationService,
                                         ObjectMapper objectMapper) {
        this.notificationService = notificationService;
        this.objectMapper = objectMapper;
    }

    @PostMapping(value = "/{channelCode}", consumes = MediaType.APPLICATION_FORM_URLENCODED_VALUE)
    public ResponseEntity<String> receiveForm(@PathVariable String channelCode,
                                              @RequestHeader Map<String, String> headers,
                                              HttpServletRequest request) {
        Map<String, String> params = new LinkedHashMap<>();
        request.getParameterMap().forEach((name, values) -> {
            if (values != null && values.length > 0) {
                params.put(name, values[0]);
            }
        });

        String rawBody;
        try {
            rawBody = objectMapper.writeValueAsString(params);
        } catch (JsonProcessingException e) {
            throw new SystemException(TradeErrorCode.SYSTEM_ERROR, "渠道表单回调序列化失败", e);
        }

        notificationService.handleNotification(channelCode, headers, rawBody);
        return ResponseEntity.ok()
                .contentType(MediaType.TEXT_PLAIN)
                .body("success");
    }
}
