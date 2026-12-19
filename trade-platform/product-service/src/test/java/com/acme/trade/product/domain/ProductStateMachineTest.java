package com.acme.trade.product.domain;

import com.acme.trade.product.domain.model.ProductStatus;
import com.acme.trade.product.domain.service.ProductStateMachine;
import com.acme.trade.shared.error.BusinessException;
import com.acme.trade.shared.error.TradeErrorCode;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 商品状态机纯单测：覆盖合法迁移、驳回重提、下架/重新上架、归档终态与非法迁移。
 */
class ProductStateMachineTest {

    @Test
    void draftCanSubmitForReview() {
        ProductStateMachine.requireTransition(ProductStatus.DRAFT, ProductStatus.PENDING_REVIEW);
        assertThat(ProductStateMachine.canTransition(ProductStatus.DRAFT, ProductStatus.PENDING_REVIEW)).isTrue();
    }

    @Test
    void pendingReviewCanApprove() {
        ProductStateMachine.requireTransition(ProductStatus.PENDING_REVIEW, ProductStatus.APPROVED);
    }

    @Test
    void pendingReviewCanReject() {
        ProductStateMachine.requireTransition(ProductStatus.PENDING_REVIEW, ProductStatus.REJECTED);
    }

    @Test
    void rejectedCanResubmit() {
        ProductStateMachine.requireTransition(ProductStatus.REJECTED, ProductStatus.PENDING_REVIEW);
        assertThat(ProductStateMachine.canTransition(ProductStatus.REJECTED, ProductStatus.PENDING_REVIEW)).isTrue();
    }

    @Test
    void approvedCanPublish() {
        ProductStateMachine.requireTransition(ProductStatus.APPROVED, ProductStatus.PUBLISHED);
    }

    @Test
    void publishedCanOffShelf() {
        ProductStateMachine.requireTransition(ProductStatus.PUBLISHED, ProductStatus.UNPUBLISHED);
    }

    @Test
    void unpublishedCanRepublish() {
        ProductStateMachine.requireTransition(ProductStatus.UNPUBLISHED, ProductStatus.PUBLISHED);
        assertThat(ProductStateMachine.canTransition(ProductStatus.UNPUBLISHED, ProductStatus.PUBLISHED)).isTrue();
    }

    @Test
    void anyUnpublishedCanArchive() {
        ProductStateMachine.requireTransition(ProductStatus.DRAFT, ProductStatus.ARCHIVED);
        ProductStateMachine.requireTransition(ProductStatus.APPROVED, ProductStatus.ARCHIVED);
        ProductStateMachine.requireTransition(ProductStatus.UNPUBLISHED, ProductStatus.ARCHIVED);
    }

    @Test
    void draftCannotPublishDirectly() {
        assertThatThrownBy(() ->
                ProductStateMachine.requireTransition(ProductStatus.DRAFT, ProductStatus.PUBLISHED))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).errorCode())
                .isEqualTo(TradeErrorCode.PRODUCT_STATE_INVALID);
    }

    @Test
    void archivedIsTerminal() {
        assertThat(ProductStateMachine.canTransition(ProductStatus.ARCHIVED, ProductStatus.PUBLISHED)).isFalse();
        assertThatThrownBy(() ->
                ProductStateMachine.requireTransition(ProductStatus.ARCHIVED, ProductStatus.DRAFT))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void publishedCannotApproveAgain() {
        assertThat(ProductStateMachine.canTransition(ProductStatus.PUBLISHED, ProductStatus.APPROVED)).isFalse();
        assertThatThrownBy(() ->
                ProductStateMachine.requireTransition(ProductStatus.PUBLISHED, ProductStatus.APPROVED))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).errorCode())
                .isEqualTo(TradeErrorCode.PRODUCT_STATE_INVALID);
    }
}
