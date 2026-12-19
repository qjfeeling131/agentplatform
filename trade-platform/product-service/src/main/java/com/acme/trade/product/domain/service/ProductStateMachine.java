package com.acme.trade.product.domain.service;

import com.acme.trade.product.domain.model.ProductStatus;
import com.acme.trade.shared.error.BusinessException;
import com.acme.trade.shared.error.TradeErrorCode;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/**
 * 商品生命周期纯状态机：不依赖 Spring / DB。
 *
 * <pre>
 * DRAFT ──submit──▶ PENDING_REVIEW ──approve──▶ APPROVED ──publish──▶ PUBLISHED
 *   ▲                  │  │                                            │ off-shelf
 *   │                  │  └──reject──▶ REJECTED ──submit──┐           ▼
 *   └──────────────────┘                                  └──▶ PENDING  UNPUBLISHED
 * PUBLISHED ◀──publish（重新上架）── UNPUBLISHED
 * 任意未发布状态 ──archive──▶ ARCHIVED
 * </pre>
 */
public final class ProductStateMachine {

    private static final Map<ProductStatus, Set<ProductStatus>> ALLOWED = new EnumMap<>(ProductStatus.class);

    static {
        ALLOWED.put(ProductStatus.DRAFT, EnumSet.of(
                ProductStatus.PENDING_REVIEW, ProductStatus.ARCHIVED));
        ALLOWED.put(ProductStatus.PENDING_REVIEW, EnumSet.of(
                ProductStatus.APPROVED, ProductStatus.REJECTED, ProductStatus.ARCHIVED));
        ALLOWED.put(ProductStatus.REJECTED, EnumSet.of(
                ProductStatus.PENDING_REVIEW, ProductStatus.ARCHIVED));
        ALLOWED.put(ProductStatus.APPROVED, EnumSet.of(
                ProductStatus.PUBLISHED, ProductStatus.ARCHIVED));
        ALLOWED.put(ProductStatus.PUBLISHED, EnumSet.of(
                ProductStatus.UNPUBLISHED, ProductStatus.ARCHIVED));
        ALLOWED.put(ProductStatus.UNPUBLISHED, EnumSet.of(
                ProductStatus.PUBLISHED, ProductStatus.ARCHIVED));
        ALLOWED.put(ProductStatus.ARCHIVED, EnumSet.noneOf(ProductStatus.class));
    }

    private ProductStateMachine() {
    }

    public static boolean canTransition(ProductStatus from, ProductStatus target) {
        if (from == null || target == null) {
            return false;
        }
        return ALLOWED.getOrDefault(from, Set.of()).contains(target);
    }

    /**
     * 校验迁移合法性，非法迁移抛 {@link TradeErrorCode#PRODUCT_STATE_INVALID}（HTTP 409）。
     */
    public static void requireTransition(ProductStatus from, ProductStatus target) {
        if (!canTransition(from, target)) {
            throw new BusinessException(TradeErrorCode.PRODUCT_STATE_INVALID,
                    "商品状态不允许从 " + from + " 迁移到 " + target);
        }
    }
}
