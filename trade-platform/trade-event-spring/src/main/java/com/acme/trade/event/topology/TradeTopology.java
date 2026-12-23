package com.acme.trade.event.topology;

/**
 * V1.1 事件总线拓扑常量与路由约定。
 *
 * <pre>
 * order.events.v1   (topic) -- order.order.#      -> payment.order-events.q
 * payment.events.v1 (topic) -- payment.payment.#   -> order.payment-events.q
 *                            \- payment.refund.#    -> order.payment-events.q
 * trade.dlx         (direct) -- &lt;queue&gt;.dlq        -> &lt;queue&gt;.dlq (classic durable)
 * </pre>
 *
 * routing key 约定为 {@code <domain>.<eventType>}，而 eventType 本身保持两段式
 * （如 payment.succeeded），因此实际 routing key 为 {@code payment.payment.succeeded}。
 */
public final class TradeTopology {

    public static final String ORDER_EXCHANGE = "order.events.v1";
    public static final String PAYMENT_EXCHANGE = "payment.events.v1";
    public static final String DLX_EXCHANGE = "trade.dlx";

    public static final String ORDER_PAYMENT_QUEUE = "order.payment-events.q";
    public static final String PAYMENT_ORDER_QUEUE = "payment.order-events.q";

    public static final String ORDER_PAYMENT_DLQ = ORDER_PAYMENT_QUEUE + ".dlq";
    public static final String PAYMENT_ORDER_DLQ = PAYMENT_ORDER_QUEUE + ".dlq";

    public static final String ORDER_BINDING_PATTERN = "order.order.#";
    public static final String PAYMENT_BINDING_PATTERN = "payment.payment.#";
    public static final String REFUND_BINDING_PATTERN = "payment.refund.#";

    private TradeTopology() {
    }

    /**
     * 按事件类型选择 Exchange：order.* 走订单交换机；payment.* / refund.* 走支付交换机。
     */
    public static String exchangeFor(String eventType) {
        if (eventType != null && eventType.startsWith("order.")) {
            return ORDER_EXCHANGE;
        }
        return PAYMENT_EXCHANGE;
    }

    /**
     * 按事件类型生成 routing key：{@code <domain>.<eventType>}。
     */
    public static String routingKeyFor(String eventType) {
        if (eventType == null || eventType.isBlank()) {
            return "unknown";
        }
        if (eventType.startsWith("order.")) {
            return "order." + eventType;
        }
        if (eventType.startsWith("refund.")) {
            return "payment." + eventType;
        }
        // payment.* 及其它支付域事件
        return "payment." + eventType;
    }

    public static String dlqRoutingKey(String queueName) {
        return queueName + ".dlq";
    }
}
