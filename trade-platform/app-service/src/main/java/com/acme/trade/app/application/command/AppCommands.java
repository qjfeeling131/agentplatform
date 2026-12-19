package com.acme.trade.app.application.command;

/**
 * 接入应用写命令。
 */
public final class AppCommands {

    private AppCommands() {
    }

    public record RegisterApp(String appId, String appName, String appType, String contact) {
    }

    public record BindTenant(String tenantId) {
    }

    public record ChangeStatus(String status) {
    }
}
