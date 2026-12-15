package com.acme.trade.order.application.event;

import java.time.Instant;

/**
 * 支付中心推送的事件负载定义。
 *
 * <p>订单中心只接受事件契约中的字段，其余业务信息不落库，保持服务边界清晰。</p>
 */
public final class PaymentEventPayloads {

    private PaymentEventPayloads() {
    }

    public record PaymentCreated(
            String paymentNo,
            String orderNo,
            String appId,
            String tenantId,
            String currency,
            long amount,
            Instant occurredAt) {
    }

    public record PaymentSucceeded(
            String paymentNo,
            String orderNo,
            String appId,
            String tenantId,
            String currency,
            long amount,
            Instant paidAt) {
    }

    public record PaymentFailed(
            String paymentNo,
            String orderNo,
            String appId,
            String tenantId,
            String reason,
            Instant occurredAt) {
    }

    public record PaymentClosed(
            String paymentNo,
            String orderNo,
            String appId,
            String tenantId,
            String reason,
            Instant occurredAt) {
    }

    public record RefundProcessing(
            String refundNo,
            String paymentNo,
            String orderNo,
            String appId,
            String tenantId,
            String currency,
            long refundAmount,
            long refundedTotalAmount,
            Instant requestedAt) {
    }

    public record RefundSucceeded(
            String refundNo,
            String paymentNo,
            String orderNo,
            String appId,
            String tenantId,
            String currency,
            long refundAmount,
            long refundedTotalAmount,
            Instant succeededAt) {
    }

    public record RefundFailed(
            String refundNo,
            String paymentNo,
            String orderNo,
            String appId,
            String tenantId,
            String reason,
            Instant occurredAt) {
    }
}
