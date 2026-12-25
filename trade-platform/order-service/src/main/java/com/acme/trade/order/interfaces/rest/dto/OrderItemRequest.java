package com.acme.trade.order.interfaces.rest.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 订单明细请求。
 *
 * @param skuId     可选的商品中心 SKU 引用（sku_id 或 sku_code）；仅 catalogVerification 启用时参与核验
 * @param productId 可选的商品中心 SPU 引用，用于校验 SKU 归属
 */
public record OrderItemRequest(
        @NotBlank @Size(max = 64) String bizItemId,
        @NotBlank @Size(max = 256) String name,
        @Min(value = 1, message = "数量必须大于 0") int quantity,
        @Min(value = 0, message = "单价不能为负数") long unitAmount,
        @Min(value = 0, message = "小计不能为负数") long totalAmount,
        @Size(max = 64) String skuId,
        @Size(max = 64) String productId) {
}
