package com.acme.trade.payment.application;

import com.acme.trade.payment.application.view.RefundView;
import com.acme.trade.payment.domain.model.PaymentOrder;
import com.acme.trade.payment.domain.model.PaymentStatus;
import com.acme.trade.payment.domain.port.PaymentOrderRepository;
import com.acme.trade.shared.context.AppContext;
import com.acme.trade.shared.error.BusinessException;
import com.acme.trade.shared.error.TradeErrorCode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 订单取消/关闭与支付成功竞争时的自动补偿入口（V1.1）。
 *
 * <p>本服务只负责定位支付单、判断是否需要退款并构造 {@link AppContext}，
 * 确定性退款与三重幂等由 {@link RefundApplicationService#createAutoCompensationRefund} 落地。
 * 所有方法加入调用方（EventConsumptionTemplate）的同一事务，保证 inbox 标记与业务写原子提交。</p>
 */
@Service
public class AutoCompensationService {

    private static final Logger log = LoggerFactory.getLogger(AutoCompensationService.class);

    private final PaymentOrderRepository paymentOrderRepository;
    private final RefundApplicationService refundApplicationService;

    public AutoCompensationService(PaymentOrderRepository paymentOrderRepository,
                                  RefundApplicationService refundApplicationService) {
        this.paymentOrderRepository = paymentOrderRepository;
        this.refundApplicationService = refundApplicationService;
    }

    /**
     * 按支付号补偿（order.compensation.requested 路径）。
     */
    @Transactional
    public CompensationOutcome compensate(String appId, String tenantId, String traceId,
                                          String paymentNo, String reason) {
        PaymentOrder payment = paymentOrderRepository.findByPaymentNo(appId, tenantId, paymentNo)
                .orElseThrow(() -> new BusinessException(TradeErrorCode.PAYMENT_NOT_FOUND,
                        "竞争补偿支付单不存在: " + paymentNo));
        return compensate(payment, traceId, reason);
    }

    /**
     * 基于已加载支付单补偿（order.cancelled/closed 查单确认成功路径）。
     */
    @Transactional
    public CompensationOutcome compensate(PaymentOrder payment, String traceId, String reason) {
        if (payment.status() != PaymentStatus.SUCCEEDED) {
            log.info("支付单状态 {} 无需自动退款 paymentNo={}", payment.status(), payment.paymentNo());
            return CompensationOutcome.skipped(payment, "STATUS_" + payment.status());
        }
        if (!payment.refundableAmount().isPositive()) {
            log.info("支付单已全额退款，跳过自动补偿 paymentNo={}", payment.paymentNo());
            return CompensationOutcome.skipped(payment, "FULLY_REFUNDED");
        }
        AppContext context = new AppContext(payment.appId(), payment.tenantId(),
                normalizeTraceId(traceId, payment.paymentNo()));
        RefundView refund = refundApplicationService.createAutoCompensationRefund(
                context, payment.paymentNo(), reason);
        return CompensationOutcome.refunded(payment, refund);
    }

    private static String normalizeTraceId(String traceId, String paymentNo) {
        if (traceId != null && !traceId.isBlank()) {
            return traceId;
        }
        return "auto-comp-" + paymentNo;
    }

    /**
     * 补偿结果：REFUNDED 表示已创建/命中确定性退款单；SKIPPED 表示支付单无需退款（幂等确认）。
     */
    public record CompensationOutcome(String paymentNo, String orderNo, String action,
                                      String refundNo, String refundStatus, String skipReason) {

        static CompensationOutcome refunded(PaymentOrder payment, RefundView refund) {
            return new CompensationOutcome(payment.paymentNo(), payment.orderNo(), "REFUNDED",
                    refund.refundNo(), refund.status(), null);
        }

        static CompensationOutcome skipped(PaymentOrder payment, String skipReason) {
            return new CompensationOutcome(payment.paymentNo(), payment.orderNo(), "SKIPPED",
                    null, null, skipReason);
        }
    }
}
