package com.acme.trade.payment.interfaces.rest;

import com.acme.trade.payment.application.ChannelNotificationService;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 支付渠道异步回调入口。
 *
 * <p>回调必须验签；同一渠道通知ID 只处理一次；返回 200 表示已接收，渠道不应重试。</p>
 */
@RestController
@RequestMapping("/api/v1/channel-callbacks")
public class ChannelCallbackController {

    private final ChannelNotificationService notificationService;

    public ChannelCallbackController(ChannelNotificationService notificationService) {
        this.notificationService = notificationService;
    }

    @PostMapping(value = "/{channelCode}", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Map<String, String>> receive(@PathVariable String channelCode,
                                                       @RequestHeader Map<String, String> headers,
                                                       @RequestBody String rawBody) {
        notificationService.handleNotification(channelCode, headers, rawBody);
        return ResponseEntity.ok(Map.of("code", "SUCCESS"));
    }
}
