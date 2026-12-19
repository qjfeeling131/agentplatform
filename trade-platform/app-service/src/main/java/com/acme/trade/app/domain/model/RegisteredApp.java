package com.acme.trade.app.domain.model;

import java.time.Instant;

/**
 * 已登记的业务接入应用。
 */
public record RegisteredApp(String appId, String appName, String appType, String status,
                            String contact, Instant createdAt, Instant updatedAt) {
}
