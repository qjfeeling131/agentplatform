package com.acme.trade.order.application.command;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * 创建订单用例入参。
 *
 * <p>appId / tenantId 由认证上下文提供，不接受请求体传入。</p>
 *
 * @param catalogVerification 显式启用的商品中心目录核价参数；为 null 或 enabled!=true 时
 *                            下单链路与历史行为完全一致（AGENT_SERVICE 自由行项目不核验）
 */
public record CreateOrderCommand(
        String bizType,
        String bizOrderNo,
        String externalUserId,
        String currency,
        long totalAmount,
        long discountAmount,
        long payableAmount,
        List<Item> items,
        Instant expireAt,
        String notifyUrl,
        CatalogVerification catalogVerification) {

    public CreateOrderCommand {
        Objects.requireNonNull(items, "items 不能为空");
        items = List.copyOf(items);
        Objects.requireNonNull(expireAt, "expireAt 不能为空");
    }

    /**
     * 历史 10 参构造器：不带目录核价参数，保持既有调用方/测试编译与行为不变。
     */
    public CreateOrderCommand(
            String bizType,
            String bizOrderNo,
            String externalUserId,
            String currency,
            long totalAmount,
            long discountAmount,
            long payableAmount,
            List<Item> items,
            Instant expireAt,
            String notifyUrl) {
        this(bizType, bizOrderNo, externalUserId, currency, totalAmount, discountAmount,
                payableAmount, items, expireAt, notifyUrl, null);
    }

    /**
     * 目录商品核价开关与渠道/报价上下文。
     */
    public record CatalogVerification(Boolean enabled, String channelCode, String quoteId) {

        public boolean isEnabled() {
            return Boolean.TRUE.equals(enabled);
        }
    }

    public record Item(String bizItemId, String name, int quantity, long unitAmount, long totalAmount,
                       String skuId, String productId) {

        /**
         * 历史 5 参构造器：无商品中心 SKU/SPU 引用（自由行项目）。
         */
        public Item(String bizItemId, String name, int quantity, long unitAmount, long totalAmount) {
            this(bizItemId, name, quantity, unitAmount, totalAmount, null, null);
        }
    }
}
