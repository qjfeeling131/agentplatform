package com.acme.trade.order.infrastructure.schedule;

import com.acme.trade.order.application.OrderApplicationService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 超时订单关闭任务：把 CREATED 且已过期的订单流转为 CLOSED。
 */
@Component
public class OrderExpiryJob {

    private static final Logger log = LoggerFactory.getLogger(OrderExpiryJob.class);

    private final OrderApplicationService orderApplicationService;
    private final int batchSize;

    public OrderExpiryJob(OrderApplicationService orderApplicationService,
                          @Value("${trade.order.expiry-scan-batch:200}") int batchSize) {
        this.orderApplicationService = orderApplicationService;
        this.batchSize = batchSize;
    }

    @Scheduled(fixedDelayString = "${trade.order.expiry-scan-interval-ms:60000}")
    public void closeExpiredOrders() {
        try {
            int closed = orderApplicationService.closeExpiredOrders(batchSize);
            if (closed > 0) {
                log.info("超时订单关闭任务完成，关闭数量={}", closed);
            }
        } catch (RuntimeException e) {
            log.error("超时订单关闭任务执行失败", e);
        }
    }
}
