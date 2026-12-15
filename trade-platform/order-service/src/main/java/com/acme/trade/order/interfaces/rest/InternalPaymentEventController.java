package com.acme.trade.order.interfaces.rest;

import com.acme.trade.order.application.OrderPaymentEventHandler;
import com.acme.trade.order.interfaces.rest.support.EventSignatureVerifier;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 内部事件入口：接收支付中心推送的支付/退款事件。
 *
 * <p>该入口不对外暴露，必须校验 HMAC 签名与时间戳；同一 eventId 重复推送返回成功但不重复处理。</p>
 */
@RestController
@RequestMapping("/internal/v1/events")
public class InternalPaymentEventController {

    private final OrderPaymentEventHandler handler;
    private final EventSignatureVerifier signatureVerifier;

    public InternalPaymentEventController(OrderPaymentEventHandler handler,
                                          EventSignatureVerifier signatureVerifier) {
        this.handler = handler;
        this.signatureVerifier = signatureVerifier;
    }

    @PostMapping(value = "/payment", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Void> receive(
            @RequestHeader("X-Event-Id") String eventId,
            @RequestHeader("X-Event-Type") String eventType,
            @RequestHeader("X-Event-Timestamp") long timestamp,
            @RequestHeader("X-Event-Signature") String signature,
            @RequestBody String rawBody) {
        signatureVerifier.verify(timestamp, eventId, rawBody, signature);
        handler.handle(eventId, eventType, rawBody);
        return ResponseEntity.ok().build();
    }
}
