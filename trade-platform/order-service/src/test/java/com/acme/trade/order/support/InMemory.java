package com.acme.trade.order.support;

import com.acme.trade.order.domain.model.OrderRefundRecord;
import com.acme.trade.order.domain.model.TradeOrder;
import com.acme.trade.order.domain.port.OrderRepository.OrderSearchFilter;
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
 * 测试替身集合：用内存实现替换数据库适配器，验证应用层与领域逻辑。
 */
public final class InMemory {

    private InMemory() {
    }

    public static final class OrderRepository implements com.acme.trade.order.domain.port.OrderRepository {

        private final Map<String, TradeOrder> orders = new LinkedHashMap<>();

        @Override
        public void insert(TradeOrder order) {
            orders.put(order.orderNo(), order);
            order.clearPendingHistory();
        }

        @Override
        public void update(TradeOrder order) {
            orders.put(order.orderNo(), order);
            order.clearPendingHistory();
        }

        @Override
        public Optional<TradeOrder> findByOrderNo(String orderNo) {
            return Optional.ofNullable(orders.get(orderNo));
        }

        @Override
        public Optional<TradeOrder> findByOrderNo(String appId, String tenantId, String orderNo) {
            return findByOrderNo(orderNo).filter(order ->
                    order.appId().equals(appId) && order.tenantId().equals(tenantId));
        }

        @Override
        public Optional<TradeOrder> findByBizOrderNo(String appId, String tenantId, String bizOrderNo) {
            return orders.values().stream()
                    .filter(order -> order.appId().equals(appId)
                            && order.tenantId().equals(tenantId)
                            && order.bizOrderNo().equals(bizOrderNo))
                    .findFirst();
        }

        @Override
        public List<TradeOrder> findExpired(Instant now, int limit) {
            return orders.values().stream()
                    .filter(order -> "CREATED".equals(order.status().name()))
                    .filter(order -> order.isExpired(now))
                    .limit(limit)
                    .toList();
        }

        @Override
        public List<TradeOrder> search(OrderSearchFilter filter, int limit, long offset) {
            return filtered(filter)
                    .sorted(java.util.Comparator
                            .comparing(TradeOrder::createdAt).reversed()
                            .thenComparing(TradeOrder::orderNo, java.util.Comparator.reverseOrder()))
                    .skip(offset)
                    .limit(limit)
                    .toList();
        }

        @Override
        public long countSearch(OrderSearchFilter filter) {
            return filtered(filter).count();
        }

        private java.util.stream.Stream<TradeOrder> filtered(OrderSearchFilter filter) {
            return orders.values().stream()
                    .filter(order -> order.appId().equals(filter.appId())
                            && order.tenantId().equals(filter.tenantId()))
                    .filter(order -> filter.orderNo() == null
                            || order.orderNo().toLowerCase().contains(filter.orderNo().toLowerCase()))
                    .filter(order -> filter.bizOrderNo() == null
                            || order.bizOrderNo().toLowerCase().contains(filter.bizOrderNo().toLowerCase()))
                    .filter(order -> filter.status() == null || order.status() == filter.status())
                    .filter(order -> filter.externalUserId() == null
                            || filter.externalUserId().equals(order.externalUserId()))
                    .filter(order -> filter.from() == null || !order.createdAt().isBefore(filter.from()))
                    .filter(order -> filter.to() == null || order.createdAt().isBefore(filter.to()));
        }

        public int size() {
            return orders.size();
        }
    }

    public static final class RefundViewRepository
            implements com.acme.trade.order.domain.port.OrderRefundViewRepository {

        private final List<OrderRefundRecord> records = new CopyOnWriteArrayList<>();

        @Override
        public void upsert(OrderRefundRecord record) {
            records.removeIf(existing -> existing.refundNo().equals(record.refundNo()));
            records.add(record);
        }

        @Override
        public List<OrderRefundRecord> findByOrderNo(String appId, String tenantId, String orderNo) {
            return records.stream()
                    .filter(record -> record.orderNo().equals(orderNo)
                            && record.appId().equals(appId)
                            && record.tenantId().equals(tenantId))
                    .toList();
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
            // 测试替身无需记录投递状态
        }

        @Override
        public void markFailed(String eventId, Instant nextAttemptAt, String error) {
            // 测试替身无需记录失败状态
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
    }

    public static final class EventConsumptionStore implements com.acme.trade.shared.event.EventConsumptionStore {

        private final List<String> consumed = new CopyOnWriteArrayList<>();

        @Override
        public boolean markConsumedIfAbsent(String consumerName, String eventId, Instant consumedAt) {
            String key = consumerName + "|" + eventId;
            if (consumed.contains(key)) {
                return false;
            }
            consumed.add(key);
            return true;
        }
    }
}
