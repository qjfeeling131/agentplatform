package com.acme.trade.order.domain.port;

import com.acme.trade.shared.context.AppContext;

import java.util.List;

/**
 * 商品中心目录核验端口：订单下单前对“显式启用目录核价”的订单做
 * 可售状态 / 渠道授权 / SKU 归属 / 服务端权威核价强校验。
 *
 * <p>fail-closed 约定：商品中心不可用或核验不通过时实现必须抛出
 * {@link com.acme.trade.shared.error.BusinessException}，不得返回放行结果。</p>
 */
public interface ProductCatalogVerifier {

    /**
     * 核验一个订单的全部明细；任一明细不合法即抛业务异常（不返回部分通过）。
     */
    VerifyResult verify(AppContext context, VerifyQuery query);

    /**
     * @param channelCode 销售渠道，空值由实现侧回落 WEB
     * @param quoteId     可选的商品中心报价单 ID（空则实时试算）
     * @param items       待核验明细（skuId 已由应用层回退为 bizItemId）
     */
    record VerifyQuery(String channelCode, String quoteId, List<VerifyItem> items) {
    }

    record VerifyItem(String skuId, String productId, int quantity,
                      long unitAmount, long totalAmount) {
    }

    record VerifyResult(boolean accepted, String currency, int itemCount) {
    }
}
