package com.acme.trade.order.application;

import com.acme.trade.order.application.command.CancelOrderCommand;
import com.acme.trade.order.application.command.CloseOrderCommand;
import com.acme.trade.order.application.command.CreateOrderCommand;
import com.acme.trade.order.application.view.OrderStatusView;
import com.acme.trade.order.application.view.OrderSummaryView;
import com.acme.trade.order.application.view.OrderView;
import com.acme.trade.order.application.view.PageView;
import com.acme.trade.order.application.view.RefundView;
import com.acme.trade.order.domain.model.CreateOrderSpec;
import com.acme.trade.order.domain.model.OrderItem;
import com.acme.trade.order.domain.model.OrderStatus;
import com.acme.trade.order.domain.model.TradeOrder;
import com.acme.trade.order.domain.port.OrderRefundViewRepository;
import com.acme.trade.order.domain.port.OrderRepository;
import com.acme.trade.order.domain.port.OrderRepository.OrderSearchFilter;
import com.acme.trade.order.domain.port.ProductCatalogVerifier;
import com.acme.trade.shared.context.AppContext;
import com.acme.trade.shared.error.BusinessException;
import com.acme.trade.shared.error.DuplicateResourceException;
import com.acme.trade.shared.error.SystemException;
import com.acme.trade.shared.error.TradeErrorCode;
import com.acme.trade.shared.id.IdGenerator;
import com.acme.trade.shared.idempotency.IdempotencyRecord;
import com.acme.trade.shared.idempotency.IdempotencyStore;
import com.acme.trade.shared.money.Money;
import com.acme.trade.shared.outbox.OutboxEventAppender;
import com.acme.trade.shared.util.Hashing;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * 订单用例编排：事务边界、幂等、权限上下文、事件投递均在本层完成。
 */
@Service
public class OrderApplicationService {

    private static final Logger log = LoggerFactory.getLogger(OrderApplicationService.class);

    private static final String SCOPE_CREATE = "ORDER_CREATE";
    private static final String EVENT_ID_PREFIX = "EVT";
    private static final String ORDER_NO_PREFIX = "ORD";
    private static final String OPERATOR_API = "API_CLIENT";

    private final OrderRepository orderRepository;
    private final OrderRefundViewRepository refundViewRepository;
    private final IdempotencyStore idempotencyStore;
    private final OutboxEventAppender outboxAppender;
    private final IdGenerator idGenerator;
    private final Clock clock;
    /**
     * 商品中心目录核验端口；仅 catalogVerification.enabled=true 的订单使用。
     * 历史 6 参构造（单元测试）下为 null，未显式启用核验的订单行为与此前完全一致。
     */
    private final ProductCatalogVerifier catalogVerifier;

    public OrderApplicationService(
            OrderRepository orderRepository,
            OrderRefundViewRepository refundViewRepository,
            IdempotencyStore idempotencyStore,
            OutboxEventAppender outboxAppender,
            IdGenerator idGenerator,
            Clock clock) {
        this(orderRepository, refundViewRepository, idempotencyStore, outboxAppender,
                idGenerator, clock, null);
    }

    @Autowired
    public OrderApplicationService(
            OrderRepository orderRepository,
            OrderRefundViewRepository refundViewRepository,
            IdempotencyStore idempotencyStore,
            OutboxEventAppender outboxAppender,
            IdGenerator idGenerator,
            Clock clock,
            ProductCatalogVerifier catalogVerifier) {
        this.orderRepository = orderRepository;
        this.refundViewRepository = refundViewRepository;
        this.idempotencyStore = idempotencyStore;
        this.outboxAppender = outboxAppender;
        this.idGenerator = idGenerator;
        this.clock = clock;
        this.catalogVerifier = catalogVerifier;
    }

    /**
     * 创建公共交易订单。幂等键重复时返回首次创建的订单。
     */
    @Transactional
    public OrderView createOrder(AppContext context, CreateOrderCommand command, String idempotencyKey) {
        Instant now = clock.instant();
        String requestHash = requestHash(command);

        Optional<IdempotencyRecord> existingRecord =
                idempotencyStore.find(SCOPE_CREATE, context.appId(), context.tenantId(), idempotencyKey);
        if (existingRecord.isPresent()) {
            return replayCreate(context, existingRecord.get(), requestHash);
        }

        Optional<TradeOrder> duplicated =
                orderRepository.findByBizOrderNo(context.appId(), context.tenantId(), command.bizOrderNo());
        if (duplicated.isPresent()) {
            log.info("业务单号已存在，幂等返回原订单 bizOrderNo={} orderNo={}",
                    command.bizOrderNo(), duplicated.get().orderNo());
            return OrderView.from(duplicated.get());
        }

        TradeOrder order = TradeOrder.create(toSpec(context, command), now, idGenerator.next(EVENT_ID_PREFIX));

        // 仅目录商品订单（catalogVerification.enabled=true）调用商品中心强校验；
        // 普通 AGENT_SERVICE 自由行项目完全不进入该路径，历史下单/退款链路不受影响。
        verifyCatalogBeforeCreate(context, command);

        try {
            orderRepository.insert(order);
            idempotencyStore.save(new IdempotencyRecord(
                    SCOPE_CREATE, context.appId(), context.tenantId(), idempotencyKey,
                    requestHash, order.orderNo(), now));
        } catch (DuplicateResourceException e) {
            log.warn("并发创建订单发生唯一键冲突，改为返回已存在订单 bizOrderNo={}", command.bizOrderNo());
            return orderRepository.findByBizOrderNo(context.appId(), context.tenantId(), command.bizOrderNo())
                    .map(OrderView::from)
                    .orElseThrow(() -> new SystemException(TradeErrorCode.SYSTEM_ERROR, "并发创建订单失败", e));
        }

        outboxAppender.appendAll(order.pullEvents());
        log.info("订单创建成功 orderNo={} bizOrderNo={} payable={}",
                order.orderNo(), order.bizOrderNo(), order.amount().payableAmount().amount());
        return OrderView.from(order);
    }

    @Transactional(readOnly = true)
    public OrderView getOrder(AppContext context, String orderNo) {
        return OrderView.from(requireOrder(context, orderNo));
    }

    @Transactional(readOnly = true)
    public OrderStatusView getStatus(AppContext context, String orderNo) {
        return OrderStatusView.from(requireOrder(context, orderNo), clock.instant());
    }

    @Transactional
    public OrderView cancelOrder(AppContext context, CancelOrderCommand command) {
        TradeOrder order = requireOrder(context, command.orderNo());
        order.cancel(command.reason(), command.operator() == null ? OPERATOR_API : command.operator(),
                clock.instant(), idGenerator.next(EVENT_ID_PREFIX));
        persistIfChanged(order);
        return OrderView.from(order);
    }

    @Transactional
    public OrderView closeOrder(AppContext context, CloseOrderCommand command) {
        TradeOrder order = requireOrder(context, command.orderNo());
        order.close(command.reason(), clock.instant(), idGenerator.next(EVENT_ID_PREFIX));
        persistIfChanged(order);
        return OrderView.from(order);
    }

    @Transactional(readOnly = true)
    public List<RefundView> listRefunds(AppContext context, String orderNo) {
        requireOrder(context, orderNo);
        return refundViewRepository.findByOrderNo(context.appId(), context.tenantId(), orderNo)
                .stream()
                .map(RefundView::from)
                .toList();
    }

    /**
     * 后台订单分页查询。appId/tenantId 强制取上下文；page 从 0 开始，size 收敛到 [1,100]。
     */
    @Transactional(readOnly = true)
    public PageView<OrderSummaryView> searchOrders(AppContext context, int page, int size,
                                                   String orderNo, String bizOrderNo, String status,
                                                   String externalUserId, Instant from, Instant to) {
        int normalizedPage = Math.max(page, 0);
        int normalizedSize = Math.min(Math.max(size, 1), 100);
        OrderStatus orderStatus = parseStatus(status);
        OrderSearchFilter filter = new OrderSearchFilter(
                context.appId(), context.tenantId(),
                blankToNull(orderNo), blankToNull(bizOrderNo), orderStatus,
                blankToNull(externalUserId), from, to);
        long total = orderRepository.countSearch(filter);
        List<OrderSummaryView> items = orderRepository
                .search(filter, normalizedSize, (long) normalizedPage * normalizedSize)
                .stream()
                .map(OrderSummaryView::from)
                .toList();
        return new PageView<>(items, normalizedPage, normalizedSize, total);
    }

    private OrderStatus parseStatus(String status) {
        if (status == null || status.isBlank()) {
            return null;
        }
        try {
            return OrderStatus.valueOf(status.trim().toUpperCase());
        } catch (IllegalArgumentException e) {
            throw new BusinessException(TradeErrorCode.VALIDATION_ERROR, "非法订单状态: " + status);
        }
    }

    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    @Transactional(readOnly = true)
    public OrderView findByBizOrderNo(AppContext context, String bizOrderNo) {
        return orderRepository.findByBizOrderNo(context.appId(), context.tenantId(), bizOrderNo)
                .map(OrderView::from)
                .orElseThrow(() -> new BusinessException(TradeErrorCode.ORDER_NOT_FOUND,
                        "业务单号对应的订单不存在: " + bizOrderNo));
    }

    /**
     * 定时任务调用：关闭已超时但未支付的订单。
     *
     * @return 实际关闭数量
     */
    @Transactional
    public int closeExpiredOrders(int limit) {
        Instant now = clock.instant();
        List<TradeOrder> expired = orderRepository.findExpired(now, limit);
        int closed = 0;
        for (TradeOrder order : expired) {
            try {
                order.close("ORDER_EXPIRED", now, idGenerator.next(EVENT_ID_PREFIX));
                persistIfChanged(order);
                closed++;
            } catch (BusinessException e) {
                log.warn("关闭超时订单失败 orderNo={} status={} reason={}",
                        order.orderNo(), order.status(), e.getMessage());
            }
        }
        return closed;
    }

    private OrderView replayCreate(AppContext context, IdempotencyRecord record, String requestHash) {
        if (!record.requestHash().equals(requestHash)) {
            throw new BusinessException(TradeErrorCode.IDEMPOTENCY_KEY_REUSED,
                    "幂等键 " + record.idempotencyKey() + " 已用于不同内容的请求");
        }
        TradeOrder order = orderRepository.findByOrderNo(context.appId(), context.tenantId(), record.resourceNo())
                .orElseThrow(() -> new SystemException(TradeErrorCode.SYSTEM_ERROR,
                        "幂等记录指向的订单不存在: " + record.resourceNo()));
        log.info("命中订单创建幂等键，返回原订单 orderNo={}", order.orderNo());
        return OrderView.from(order);
    }

    private void persistIfChanged(TradeOrder order) {
        if (order.pendingHistory().isEmpty()) {
            return;
        }
        orderRepository.update(order);
        outboxAppender.appendAll(order.pullEvents());
        log.info("订单状态变更 orderNo={} status={}", order.orderNo(), order.status());
    }

    private TradeOrder requireOrder(AppContext context, String orderNo) {
        return orderRepository.findByOrderNo(context.appId(), context.tenantId(), orderNo)
                .orElseThrow(() -> new BusinessException(TradeErrorCode.ORDER_NOT_FOUND, "订单不存在: " + orderNo));
    }

    /**
     * 显式目录核价订单的下单前强校验。未启用时直接返回；启用但核验端口缺失时 fail-closed。
     * 商品中心返回的业务错误（SKU 不存在/状态非法/未授权/金额不一致等）原样透传错误码。
     */
    private void verifyCatalogBeforeCreate(AppContext context, CreateOrderCommand command) {
        CreateOrderCommand.CatalogVerification verification = command.catalogVerification();
        if (verification == null || !verification.isEnabled()) {
            return;
        }
        if (catalogVerifier == null) {
            log.error("目录核价已启用但 ProductCatalogVerifier 未装配，拒绝下单 bizOrderNo={}",
                    command.bizOrderNo());
            throw new BusinessException(TradeErrorCode.DEPENDENCY_UNAVAILABLE,
                    "商品目录核验器未配置，无法执行下单前校验");
        }
        List<ProductCatalogVerifier.VerifyItem> items = command.items().stream()
                .map(item -> new ProductCatalogVerifier.VerifyItem(
                        // 明细未显式传 skuId 时，兼容以 bizItemId 作为 SKU 引用（P-006/P-008 旧调用形态）。
                        item.skuId() != null && !item.skuId().isBlank() ? item.skuId() : item.bizItemId(),
                        item.productId(),
                        item.quantity(),
                        item.unitAmount(),
                        item.totalAmount()))
                .toList();
        ProductCatalogVerifier.VerifyResult result = catalogVerifier.verify(
                context,
                new ProductCatalogVerifier.VerifyQuery(
                        verification.channelCode(), verification.quoteId(), items));
        log.info("商品中心目录核价通过 bizOrderNo={} items={} currency={}",
                command.bizOrderNo(), result.itemCount(), result.currency());
    }

    private CreateOrderSpec toSpec(AppContext context, CreateOrderCommand command) {
        String currency = command.currency();
        List<OrderItem> items = command.items().stream()
                .map(item -> new OrderItem(item.bizItemId(), item.name(), item.quantity(),
                        Money.of(item.unitAmount(), currency), Money.of(item.totalAmount(), currency)))
                .toList();
        return new CreateOrderSpec(
                idGenerator.next(ORDER_NO_PREFIX),
                context.appId(),
                context.tenantId(),
                command.bizType(),
                command.bizOrderNo(),
                command.externalUserId(),
                items,
                Money.of(command.totalAmount(), currency),
                Money.of(command.discountAmount(), currency),
                Money.of(command.payableAmount(), currency),
                command.expireAt(),
                command.notifyUrl());
    }

    private String requestHash(CreateOrderCommand command) {
        StringBuilder canonical = new StringBuilder()
                .append(command.bizType()).append('|')
                .append(command.bizOrderNo()).append('|')
                .append(command.currency()).append('|')
                .append(command.totalAmount()).append('|')
                .append(command.discountAmount()).append('|')
                .append(command.payableAmount()).append('|')
                .append(command.expireAt()).append('|');
        for (CreateOrderCommand.Item item : command.items()) {
            canonical.append(item.bizItemId()).append(':')
                    .append(item.quantity()).append(':')
                    .append(item.unitAmount()).append(':')
                    .append(item.totalAmount()).append(';');
        }
        return Hashing.sha256Hex(canonical.toString());
    }
}
