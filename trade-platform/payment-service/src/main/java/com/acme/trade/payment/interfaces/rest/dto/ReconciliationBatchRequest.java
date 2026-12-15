package com.acme.trade.payment.interfaces.rest.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * 创建对账批次请求。
 */
public record ReconciliationBatchRequest(
        @NotBlank @Pattern(regexp = "\\d{4}-\\d{2}-\\d{2}", message = "bizDate 必须是 yyyy-MM-dd") String bizDate,
        @NotBlank @Size(max = 32) String channelCode) {
}
