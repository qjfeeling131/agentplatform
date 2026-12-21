package com.acme.trade.payment.support;

import com.acme.trade.payment.domain.model.PaymentAttempt;
import com.acme.trade.payment.domain.model.PaymentOrder;
import com.acme.trade.payment.domain.model.RefundOrder;
import com.acme.trade.payment.domain.port.MerchantRoute;
import com.acme.trade.payment.domain.port.MerchantRouteResolver;
import com.acme.trade.payment.domain.port.OrderCenterPort;
import com.acme.trade.payment.domain.port.OrderSnapshot;
import com.acme.trade.payment.domain.port.PaymentOrderRepository.PaymentSearchFilter;
import com.acme.trade.payment.domain.port.RefundOrderRepository.RefundSearchFilter;
import com.acme.trade.shared.idempotency.IdempotencyRecord;
import com.acme.trade.shared.outbox.OutboxMessage;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * 支付中心测试替身：内存实现领域端口，便于在无数据库环境下验证用例。
 */
public final class InMemory {

    private InMemory() {
    }

    public static final class PaymentOrderRepository
            implements com.acme.trade.payment.domain.port.PaymentOrderRepository {

        private final Map<String, PaymentOrder> orders = new LinkedHashMap<>();

        @Override
        public void insert(PaymentOrder paymentOrder) {
            orders.put(paymentOrder.paymentNo(), paymentOrder);
            paymentOrder.clearPendingHistory();
        }

        @Override
        public void update(PaymentOrder paymentOrder) {
            orders.put(paymentOrder.paymentNo(), paymentOrder);
            paymentOrder.clearPendingHistory();
        }

        @Override
        public Optional<PaymentOrder> findByPaymentNo(String paymentNo) {
            return Optional.ofNullable(orders.get(paymentNo));
        }

        @Override
        public Optional<PaymentOrder> findByPaymentNo(String appId, String tenantId, String paymentNo) {
            return findByPaymentNo(paymentNo).filter(payment ->
                    payment.appId().equals(appId) && payment.tenantId().equals(tenantId));
        }

        @Override
        public Optional<PaymentOrder> lockByPaymentNo(String appId, String tenantId, String paymentNo) {
            return findByPaymentNo(appId, tenantId, paymentNo);
        }

        @Override
        public List<PaymentOrder> findActiveByOrderNo(String appId, String tenantId, String orderNo) {
            return orders.values().stream()
                    .filter(payment -> payment.orderNo().equals(orderNo)
                            && payment.appId().equals(appId)
                            && payment.tenantId().equals(tenantId)
                            && !"CLOSED".equals(payment.status().name()))
                    .toList();
        }

        @Override
        public List<PaymentOrder> listSucceededBetween(String appId, String tenantId, Instant from,
                                                       Instant to, String channelCode) {
            return orders.values().stream()
                    .filter(payment -> "SUCCEEDED".equals(payment.status().name()))
                    .filter(payment -> payment.channelCode().equals(channelCode))
                    .filter(payment -> payment.paidAt() != null
                            && !payment.paidAt().isBefore(from) && payment.paidAt().isBefore(to))
                    .toList();
        }

        @Override
        public List<PaymentOrder> listStuckBefore(Instant updatedBefore, int limit) {
            return orders.values().stream()
                    .filter(payment -> "PAYING".equals(payment.status().name())
                            || "UNKNOWN".equals(payment.status().name()))
                    .filter(payment -> payment.updatedAt() != null && payment.updatedAt().isBefore(updatedBefore))
                    .limit(limit)
                    .toList();
        }

        @Override
        public List<PaymentOrder> listUnresolvedBetween(String appId, String tenantId, Instant from,
                                                        Instant to, String channelCode) {
            return orders.values().stream()
                    .filter(payment -> payment.appId().equals(appId) && payment.tenantId().equals(tenantId))
                    .filter(payment -> payment.channelCode().equals(channelCode))
                    .filter(payment -> !"SUCCEEDED".equals(payment.status().name())
                            && !"CLOSED".equals(payment.status().name()))
                    .filter(payment -> payment.createdAt() != null
                            && !payment.createdAt().isBefore(from) && payment.createdAt().isBefore(to))
                    .toList();
        }

        @Override
        public List<PaymentOrder> search(PaymentSearchFilter filter, int limit, long offset) {
            return filtered(filter)
                    .sorted(java.util.Comparator
                            .comparing(PaymentOrder::createdAt).reversed()
                            .thenComparing(PaymentOrder::paymentNo, java.util.Comparator.reverseOrder()))
                    .skip(offset)
                    .limit(limit)
                    .toList();
        }

        @Override
        public long countSearch(PaymentSearchFilter filter) {
            return filtered(filter).count();
        }

        private java.util.stream.Stream<PaymentOrder> filtered(PaymentSearchFilter filter) {
            return orders.values().stream()
                    .filter(payment -> payment.appId().equals(filter.appId())
                            && payment.tenantId().equals(filter.tenantId()))
                    .filter(payment -> filter.paymentNo() == null
                            || payment.paymentNo().toLowerCase().contains(filter.paymentNo().toLowerCase()))
                    .filter(payment -> filter.orderNo() == null
                            || payment.orderNo().toLowerCase().contains(filter.orderNo().toLowerCase()))
                    .filter(payment -> filter.channelCode() == null
                            || filter.channelCode().equals(payment.channelCode()))
                    .filter(payment -> filter.status() == null || payment.status() == filter.status())
                    .filter(payment -> filter.from() == null || !payment.createdAt().isBefore(filter.from()))
                    .filter(payment -> filter.to() == null || payment.createdAt().isBefore(filter.to()));
        }
    }

    public static final class PaymentAttemptRepository
            implements com.acme.trade.payment.domain.port.PaymentAttemptRepository {

        private final List<PaymentAttempt> attempts = new CopyOnWriteArrayList<>();

        @Override
        public void insert(PaymentAttempt attempt) {
            attempts.add(attempt);
        }

        @Override
        public void update(PaymentAttempt attempt) {
            // 内存对象本身即最新状态
        }

        @Override
        public Optional<PaymentAttempt> findLatestByPaymentNo(String paymentNo) {
            List<PaymentAttempt> matched = listByPaymentNo(paymentNo);
            return matched.isEmpty() ? Optional.empty() : Optional.of(matched.get(matched.size() - 1));
        }

        @Override
        public List<PaymentAttempt> listByPaymentNo(String paymentNo) {
            return attempts.stream().filter(attempt -> attempt.paymentNo().equals(paymentNo)).toList();
        }
    }

    public static final class RefundOrderRepository
            implements com.acme.trade.payment.domain.port.RefundOrderRepository {

        private final Map<String, RefundOrder> refunds = new LinkedHashMap<>();

        @Override
        public void insert(RefundOrder refundOrder) {
            refunds.put(refundOrder.refundNo(), refundOrder);
            refundOrder.clearPendingHistory();
        }

        @Override
        public void update(RefundOrder refundOrder) {
            refunds.put(refundOrder.refundNo(), refundOrder);
            refundOrder.clearPendingHistory();
        }

        @Override
        public Optional<RefundOrder> findByRefundNo(String refundNo) {
            return Optional.ofNullable(refunds.get(refundNo));
        }

        @Override
        public Optional<RefundOrder> findByRefundNo(String appId, String tenantId, String refundNo) {
            return findByRefundNo(refundNo).filter(refund ->
                    refund.appId().equals(appId) && refund.tenantId().equals(tenantId));
        }

        @Override
        public List<RefundOrder> listByPaymentNo(String paymentNo) {
            return refunds.values().stream().filter(refund -> refund.paymentNo().equals(paymentNo)).toList();
        }

        @Override
        public List<RefundOrder> search(RefundSearchFilter filter, int limit, long offset) {
            return filtered(filter)
                    .sorted(java.util.Comparator
                            .comparing(RefundOrder::requestedAt).reversed()
                            .thenComparing(RefundOrder::refundNo, java.util.Comparator.reverseOrder()))
                    .skip(offset)
                    .limit(limit)
                    .toList();
        }

        @Override
        public long countSearch(RefundSearchFilter filter) {
            return filtered(filter).count();
        }

        private java.util.stream.Stream<RefundOrder> filtered(RefundSearchFilter filter) {
            return refunds.values().stream()
                    .filter(refund -> refund.appId().equals(filter.appId())
                            && refund.tenantId().equals(filter.tenantId()))
                    .filter(refund -> filter.refundNo() == null
                            || refund.refundNo().toLowerCase().contains(filter.refundNo().toLowerCase()))
                    .filter(refund -> filter.paymentNo() == null
                            || refund.paymentNo().toLowerCase().contains(filter.paymentNo().toLowerCase()))
                    .filter(refund -> filter.orderNo() == null
                            || refund.orderNo().toLowerCase().contains(filter.orderNo().toLowerCase()))
                    .filter(refund -> filter.status() == null || refund.status() == filter.status())
                    .filter(refund -> filter.from() == null || !refund.requestedAt().isBefore(filter.from()))
                    .filter(refund -> filter.to() == null || refund.requestedAt().isBefore(filter.to()));
        }
    }

    public static final class IdempotencyStore implements com.acme.trade.shared.idempotency.IdempotencyStore {

        private final Map<String, IdempotencyRecord> records = new LinkedHashMap<>();

        @Override
        public Optional<IdempotencyRecord> find(String scope, String appId, String tenantId, String idempotencyKey) {
            return Optional.ofNullable(records.get(key(scope, appId, tenantId, idempotencyKey)));
        }

        @Override
        public void save(IdempotencyRecord record) {
            records.put(key(record.scope(), record.appId(), record.tenantId(), record.idempotencyKey()), record);
        }

        private String key(String scope, String appId, String tenantId, String idempotencyKey) {
            return scope + "|" + appId + "|" + tenantId + "|" + idempotencyKey;
        }
    }

    public static final class OutboxStore implements com.acme.trade.shared.outbox.OutboxStore {

        private final List<OutboxMessage> messages = new ArrayList<>();

        @Override
        public void append(OutboxMessage message) {
            messages.add(message);
        }

        @Override
        public List<OutboxMessage> fetchDispatchable(int limit, Instant now) {
            return messages.stream().limit(limit).toList();
        }

        @Override
        public void markDispatched(String eventId, Instant dispatchedAt) {
            // 测试替身
        }

        @Override
        public void markFailed(String eventId, Instant nextAttemptAt, String error) {
            // 测试替身
        }

        @Override
        public List<OutboxMessage> fetchDeadLetters(int limit) {
            return List.of();
        }

        @Override
        public boolean requeueDeadLetter(String eventId, Instant now) {
            return false;
        }

        public List<OutboxMessage> messages() {
            return List.copyOf(messages);
        }

        public List<String> eventTypes() {
            return messages.stream().map(OutboxMessage::eventType).toList();
        }
    }

    public static final class PaymentNotificationStore
            implements com.acme.trade.payment.domain.port.PaymentNotificationStore {

        private final List<String> received = new CopyOnWriteArrayList<>();

        @Override
        public boolean markReceivedIfAbsent(String channelCode, String notificationId,
                                            String rawPayload, Instant receivedAt) {
            String key = channelCode + "|" + notificationId;
            if (received.contains(key)) {
                return false;
            }
            received.add(key);
            return true;
        }
    }

    public static final class MerchantRouteResolver
            implements com.acme.trade.payment.domain.port.MerchantRouteResolver {

        public static final String MERCHANT_ID = "MERCHANT_DEFAULT";
        public static final String SIGN_SECRET = "test-sign-secret";

        @Override
        public MerchantRoute resolve(String appId, String tenantId, String channelCode) {
            return new MerchantRoute(MERCHANT_ID, channelCode, Map.of("sign_secret", SIGN_SECRET));
        }

        @Override
        public MerchantRoute resolveByMerchant(String merchantId, String channelCode) {
            return new MerchantRoute(merchantId, channelCode, Map.of("sign_secret", SIGN_SECRET));
        }
    }

    public record StubOrderCenter(OrderSnapshot snapshot) implements OrderCenterPort {

        @Override
        public OrderSnapshot fetchOrder(String appId, String tenantId, String orderNo) {
            return snapshot;
        }
    }
}
