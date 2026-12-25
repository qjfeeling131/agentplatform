package com.acme.trade.order.interfaces.rest.dto;

import com.acme.trade.order.application.command.CreateOrderCommand;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;

/**
 * 创建订单请求。
 *
 * <p>appId / tenantId 不在此处，必须由认证上下文（网关注入的请求头）提供。</p>
 *
 * @param catalogVerification 可选的商品中心目录核价开关；缺省/null 时下单链路与历史行为一致，
 *                            仅当 enabled=true 才执行可售/授权/SKU 归属/服务端核价强校验
 */
public record CreateOrderRequest(
        @NotBlank @Size(max = 64) String bizType,
        @NotBlank @Size(max = 128) String bizOrderNo,
        @Size(max = 128) String externalUserId,
        @NotBlank @Pattern(regexp = "[A-Za-z]{3}", message = "currency 必须是 ISO-4217 三位字母代码") String currency,
        @NotNull @Valid OrderAmountRequest amount,
        @NotEmpty @Valid List<OrderItemRequest> items,
        @NotNull Instant expireAt,
        @Size(max = 512) String notifyUrl,
        @Valid CatalogVerificationRequest catalogVerification) {

    /**
     * 目录核价请求参数。
     */
    public record CatalogVerificationRequest(
            Boolean enabled,
            @Size(max = 32) String channelCode,
            @Size(max = 64) String quoteId) {
    }

    public CreateOrderCommand toCommand() {
        CreateOrderCommand.CatalogVerification catalog = catalogVerification == null ? null
                : new CreateOrderCommand.CatalogVerification(
                        catalogVerification.enabled(),
                        catalogVerification.channelCode(),
                        catalogVerification.quoteId());
        return new CreateOrderCommand(
                bizType,
                bizOrderNo,
                externalUserId,
                currency,
                amount.totalAmount(),
                amount.discountAmount(),
                amount.payableAmount(),
                items.stream()
                        .map(item -> new CreateOrderCommand.Item(
                                item.bizItemId(), item.name(), item.quantity(), item.unitAmount(),
                                item.totalAmount(), item.skuId(), item.productId()))
                        .toList(),
                expireAt,
                notifyUrl,
                catalog);
    }
}
