package com.acme.trade.payment.domain.port;

import com.acme.trade.payment.domain.model.PaymentAttempt;

import java.util.List;
import java.util.Optional;

/**
 * 支付尝试仓储端口。
 */
public interface PaymentAttemptRepository {

    void insert(PaymentAttempt attempt);

    void update(PaymentAttempt attempt);

    Optional<PaymentAttempt> findLatestByPaymentNo(String paymentNo);

    List<PaymentAttempt> listByPaymentNo(String paymentNo);
}
