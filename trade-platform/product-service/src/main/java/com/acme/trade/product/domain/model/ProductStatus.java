package com.acme.trade.product.domain.model;

/**
 * 商品 SPU 生命周期状态。
 *
 * <p>与 PRD 的差异：下架态按实施计划统一命名为 {@code UNPUBLISHED}（PRD DDL 中为 OFF_SHELF），
 * 对外 JSON 与冒烟脚本均使用 UNPUBLISHED。</p>
 */
public enum ProductStatus {
    DRAFT,
    PENDING_REVIEW,
    APPROVED,
    REJECTED,
    PUBLISHED,
    UNPUBLISHED,
    ARCHIVED
}
